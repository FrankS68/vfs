package consulting.segieth.vfs.drive;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import consulting.segieth.vfs.ai.AiLockRepository;
import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.FileNodeRepository;
import consulting.segieth.vfs.domain.FileSystem;
import consulting.segieth.vfs.domain.FileSystemRepository;
import consulting.segieth.vfs.domain.FileVote;
import consulting.segieth.vfs.domain.FileVote.Vote;
import consulting.segieth.vfs.domain.FileVoteRepository;
import consulting.segieth.vfs.domain.Tag;
import consulting.segieth.vfs.domain.TagRepository;
import consulting.segieth.vfs.drive.DriveInfoFile.Entry;
import consulting.segieth.vfs.drive.DriveInfoFile.Journal;
import consulting.segieth.vfs.service.FileSystemService;

/**
 * Zwei Rechner an einem Laufwerk: dieser Rechner mit seiner DB, der andere („b“) nur über
 * seine Datei in {@code .vfs}, die der Test von Hand schreibt.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
// nicht @Transactional (der Abgleich braucht echte Commits): danach frische DB für die anderen Tests
@DirtiesContext
class DriveInfoServiceTest {

    private static final String U = "google_42";

    @Autowired DriveInfoService service;
    @Autowired FileSystemService fileSystems;
    @Autowired FileSystemRepository systems;
    @Autowired FileNodeRepository nodes;
    @Autowired FileVoteRepository votes;
    @Autowired TagRepository tags;
    @Autowired AiLockRepository locks;
    @Autowired PlatformTransactionManager tm;

    @TempDir Path root;

    private TransactionTemplate tx;
    private String system;
    private FileNode bild;

    @BeforeEach
    void setUp() throws Exception {
        tx = new TransactionTemplate(tm);
        system = "Netz-" + System.nanoTime();
        Files.createDirectories(root.resolve("Sylt"));
        Files.writeString(root.resolve("a.jpg"), "a");
        Files.writeString(root.resolve("Sylt").resolve("b.jpg"), "b");
        FileSystem fs = fileSystems.create(system, system, "system", root.toString(), "", null);
        fs.setDriveInfo(true);
        systems.save(fs);
        fileSystems.scanSync(fs); // a.jpg und Sylt, aber nicht Sylt/b.jpg
        bild = nodes.findBySystemAndAddress(system, root.resolve("a.jpg").toString());
        service.syncNow();
    }

    @Test
    void eigeneAenderungenLandenBeimAnderenRechner() throws Exception {
        // b kennt das Laufwerk neu
        writePeer(peer());
        tagAndVote();
        service.syncNow();

        Journal me = own();
        assertTrue(me.full().containsKey("b"), "vollständiger Stand für b");
        List<Entry> entries = entries(me);
        assertTrue(entries.stream().anyMatch(e -> e.rel().equals("a.jpg") && e.part().equals("tags/" + U)
                && e.merge() && e.data().equals(List.of("+Urlaub/Sylt"))), entries.toString());
        assertTrue(entries.stream().anyMatch(e -> e.part().equals("bewertung/" + U) && e.data().get(0).equals("KEEP")));

        // b hat alles gelesen: die Datei wird wieder leer
        Journal b = peer();
        b.read().put(me.id(), me.next() - 1);
        writePeer(b);
        service.syncNow();
        assertTrue(own().entries().isEmpty(), "gelesen und gelöscht");

        // eine neue Änderung hier kommt als „=“ in die Datei
        tx.executeWithoutResult(s -> votes.findByFileNodeAndUserId(bild, U).get().setVote(Vote.TRASH));
        service.syncNow();
        List<Entry> now = entries(own());
        assertEquals(1, now.size(), now.toString());
        assertFalse(now.get(0).merge());
        assertEquals(List.of("TRASH", "Frank"), now.get(0).data());
    }

    @Test
    void aenderungenDesAnderenRechnersKommenInDieDb() throws Exception {
        writePeer(peer());
        service.syncNow(); // b neu: hier vollständiger Stand für b
        String self = own().id();

        LocalDateTime later = LocalDateTime.now().plusMinutes(1);
        Journal b = peer();
        b.read().put(self, own().next() - 1);
        long start = b.append(new Entry("a.jpg", "tags/" + U, false, later, List.of("Urlaub/Sylt", "+Familie")));
        b.full().put(self, start);
        b.append(new Entry("a.jpg", "bewertung/" + U, false, later, List.of("KEEP", "Frank")));
        b.append(new Entry("Sylt", "sperre", false, later, List.of(U)));
        b.append(new Entry("Sylt/b.jpg", "bewertung/" + U, false, later, List.of("TRASH", "Frank")));
        writePeer(b);
        service.syncNow();

        assertEquals(Set.of("Urlaub/Sylt", "Familie"), tagPaths(bild));
        assertEquals(Vote.KEEP, tx.execute(s -> votes.findByFileNodeAndUserId(bild, U).get().getVote()));
        assertTrue(locks.findBySystemAndAddress(system, root.resolve("Sylt").toString()).isPresent());
        assertEquals(start + 3, own().read().get("b"));
        assertTrue(entries(own()).isEmpty(), "Übernommenes wird nicht zurückgeschickt");

        // b.jpg kennt dieser Rechner erst, wenn der Ordner eingelesen wird
        FileNode sylt = nodes.findBySystemAndAddress(system, root.resolve("Sylt").toString());
        fileSystems.scanSync(sylt);
        service.syncNow();
        FileNode b2 = nodes.findBySystemAndAddress(system, root.resolve("Sylt").resolve("b.jpg").toString());
        assertEquals(Vote.TRASH, tx.execute(s -> votes.findByFileNodeAndUserId(b2, U).get().getVote()));

        // eine ältere Änderung von b verliert gegen eine neuere hier
        tx.executeWithoutResult(s -> votes.findByFileNodeAndUserId(bild, U).get().setVote(Vote.UNDECIDED));
        service.syncNow();
        Journal b3 = peer();
        b3.read().put(self, own().next() - 1);
        b3.full().put(self, start);
        b3.entries().putAll(b.entries());
        b3.append(new Entry("a.jpg", "bewertung/" + U, false, later.minusDays(1), List.of("TRASH", "Frank")));
        writePeer(b3);
        service.syncNow();
        assertEquals(Vote.UNDECIDED, tx.execute(s -> votes.findByFileNodeAndUserId(bild, U).get().getVote()));
    }

    private void tagAndVote() {
        tx.executeWithoutResult(s -> {
            Tag urlaub = tags.save(new Tag("Urlaub", null, U, true));
            Tag sylt = tags.save(new Tag("Sylt", urlaub, U, true));
            FileNode n = nodes.findById(bild.getId()).get();
            n.addTag(sylt);
            votes.save(new FileVote(n, U, "Frank", Vote.KEEP));
        });
    }

    private Set<String> tagPaths(FileNode node) {
        return tx.execute(s -> nodes.findById(node.getId()).get().getTags().stream()
                .filter(t -> U.equals(t.getOwnerUserId()))
                .map(Tag::getFullPath).collect(Collectors.toSet()));
    }

    private Journal peer() {
        Journal b = new Journal("b");
        b.name = "anderer-rechner";
        b.active = LocalDateTime.now();
        return b;
    }

    private void writePeer(Journal b) throws Exception {
        DriveInfoFile.write(root, b);
        // gleiche Sekunde: Änderungszeit sicher anders
        Files.setLastModifiedTime(DriveInfoFile.file(root, "b"),
                java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + (long) (Math.random() * 100000)));
    }

    private Journal own() throws Exception {
        String id = service.selfId();
        Path file = DriveInfoFile.file(root, id);
        assertTrue(Files.exists(file));
        return DriveInfoFile.read(file, id);
    }

    private static List<Entry> entries(Journal j) {
        return j.entries().values().stream().map(DriveInfoFile::decode).toList();
    }
}
