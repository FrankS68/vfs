package consulting.segieth.vfs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import consulting.segieth.vfs.ai.AiAnalysis;
import consulting.segieth.vfs.ai.AiAnalysisRepository;
import consulting.segieth.vfs.ai.AiLock;
import consulting.segieth.vfs.ai.AiLockRepository;
import consulting.segieth.vfs.ai.FaceCheck;
import consulting.segieth.vfs.ai.FaceCheckRepository;
import consulting.segieth.vfs.ai.TagSuggestion;
import consulting.segieth.vfs.ai.TagSuggestionRepository;
import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.FileNodeRepository;
import consulting.segieth.vfs.domain.FileSystem;
import consulting.segieth.vfs.domain.FileSystemRepository;
import consulting.segieth.vfs.domain.FileVote;
import consulting.segieth.vfs.domain.FileVoteRepository;
import consulting.segieth.vfs.domain.ImageFile;
import consulting.segieth.vfs.domain.Tag;
import consulting.segieth.vfs.domain.TagRepository;
import consulting.segieth.vfs.service.FileSystemMergeService;
import consulting.segieth.vfs.service.FileSystemMergeService.Result;
import consulting.segieth.vfs.service.FileSystemService;
import consulting.segieth.vfs.service.TreeService;
import consulting.segieth.vfs.service.VFSNode;
import jakarta.persistence.EntityManager;

/** „WildKamera“ zuerst aufgenommen, dann „P“, das es enthält: einhängen. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@Transactional
class FileSystemMergeServiceTest {

    private static final String WILD = "P:\\Shared Pictures\\WildKamera";

    @Autowired FileSystemMergeService merge;
    @Autowired FileSystemService fileSystems;
    @Autowired FileSystemRepository systems;
    @Autowired FileNodeRepository nodes;
    @Autowired FileVoteRepository votes;
    @Autowired TagRepository tags;
    @Autowired AiAnalysisRepository analyses;
    @Autowired FaceCheckRepository faces;
    @Autowired TagSuggestionRepository suggestions;
    @Autowired AiLockRepository locks;
    @Autowired TreeService tree;
    @Autowired EntityManager em;

    @TempDir Path dir;

    private Tag reh, wald, kamera;

    @BeforeEach
    void setUp() {
        reh = tags.save(new Tag("Reh", null, "frank", true));
        wald = tags.save(new Tag("Wald", null, "frank", true));
        kamera = tags.save(new Tag("Kamera", null, "frank", true));
    }

    @Test
    void erkenntVerschachtelung() {
        assertTrue(FileSystemMergeService.contains("P:\\", WILD));
        assertTrue(FileSystemMergeService.contains("p:\\shared pictures", WILD), "Windows: Schreibweise egal");
        assertTrue(FileSystemMergeService.contains(WILD + "\\", WILD), "derselbe Ordner");
        assertFalse(FileSystemMergeService.contains(WILD, WILD + "2"), "ähnlicher Name ist nicht darin");
        assertTrue(FileSystemMergeService.contains("/", "/home/frank"));
        assertFalse(FileSystemMergeService.contains("/home/Frank", "/home/frank/x"), "Linux: Schreibweise zählt");

        FileSystem wild = root("WildKamera", WILD);
        FileSystem p = root("P", "P:\\");
        FileSystem shared = root("Shared", "P:\\Shared Pictures");
        root("WildKamera2", WILD + "2");

        assertEquals(shared.getId(), merge.container(wild).orElseThrow().getId(), "das tiefste");
        assertTrue(merge.container(p).isEmpty());
        assertEquals(List.of(shared.getId()), merge.contained(p).stream().map(FileSystem::getId).toList(),
                "nur die direkt darin, WildKamera hängt an Shared");
        assertEquals(Set.of("WildKamera", "WildKamera2"),
                merge.contained(shared).stream().map(FileSystem::getName).collect(Collectors.toSet()));
    }

    @Test
    void fuehrtZusammenUndLaesstVerknuepfung() {
        FileSystem wild = root("WildKamera", WILD);
        // erst WildKamera gescannt und verschlagwortet ...
        tagged(wild, reh, kamera);
        dir("WildKamera", WILD + "\\2026");
        ImageFile rehAlt = image("WildKamera", WILD + "\\2026\\reh.jpg", reh);
        ImageFile neu = image("WildKamera", WILD + "\\2026\\neu.jpg", reh);
        dir("WildKamera", WILD + "\\2027");
        ImageFile spaet = image("WildKamera", WILD + "\\2027\\spaet.jpg");
        FileVote alt = votes.save(new FileVote(rehAlt, "frank", "Frank", FileVote.Vote.TRASH));
        analyses.save(new AiAnalysis(rehAlt.getId(), "frank", "pixtral"));
        faces.save(new FaceCheck(rehAlt.getId(), false, 0.1f));
        suggestions.save(new TagSuggestion(neu.getId(), "frank", "Natur/Reh"));
        locks.save(new AiLock("WildKamera", WILD + "\\2027", "frank"));

        // ... dann P aufgenommen und bis in WildKamera/2026 aufgeklappt
        FileSystem p = root("P", "P:\\");
        dir("P", "P:\\Shared Pictures");
        FileNode twin = dir("P", WILD);
        dir("P", WILD + "\\2026");
        ImageFile rehP = image("P", WILD + "\\2026\\reh.jpg", wald);
        votes.save(new FileVote(rehP, "frank", "Frank", FileVote.Vote.KEEP));
        image("P", WILD + "\\2026\\fuchs.jpg");
        em.flush();
        // die Bewertung in P ist älter
        em.createNativeQuery("UPDATE file_vote SET voted_at = TIMESTAMP '2020-01-01 00:00:00' WHERE file_node_id = :id")
                .setParameter("id", rehP.getId()).executeUpdate();
        em.clear();

        Result result = merge.merge(wild, p, n -> { });

        assertEquals(2, result.merged(), "2026 und reh.jpg gab es in beiden");
        assertEquals(3, result.moved(), "neu.jpg, 2027 und spaet.jpg nur in WildKamera");
        assertTrue(result.link());
        assertTrue(result.summary().contains("ist jetzt eine Verknüpfung"), result.summary());

        // in WildKamera steht nur noch die Verknüpfung
        FileSystem link = systems.findById(wild.getId()).orElseThrow();
        assertEquals(FileSystemMergeService.LINK, link.getType());
        assertEquals(WILD, link.getAddress());
        assertEquals(1L, em.createQuery("SELECT COUNT(f) FROM FileNode f WHERE f.system = 'WildKamera'", Long.class)
                .getSingleResult());

        // Tags vereinigt, die neuere Bewertung gilt, KI-Daten hängen am Bild in P
        FileNode rehNow = nodes.findBySystemAndAddress("P", WILD + "\\2026\\reh.jpg");
        assertEquals(rehP.getId(), rehNow.getId());
        assertEquals(Set.of("Reh", "Wald"), names(rehNow));
        List<FileVote> rehVotes = votes.findAll().stream().filter(v -> v.getFileNode().getId().equals(rehP.getId())).toList();
        assertEquals(1, rehVotes.size());
        assertEquals(FileVote.Vote.TRASH, rehVotes.get(0).getVote());
        assertEquals(alt.getId(), rehVotes.get(0).getId());
        assertTrue(analyses.findByFileNodeIdAndUserId(rehP.getId(), "frank").isPresent());
        assertTrue(faces.findByFileNodeId(rehP.getId()).isPresent());
        assertTrue(faces.findByFileNodeId(rehAlt.getId()).isEmpty());

        // Ohne Gegenstück: umgezogen, mit Tags und Vorschlägen
        FileNode neuNow = nodes.findBySystemAndAddress("P", WILD + "\\2026\\neu.jpg");
        assertEquals(neu.getId(), neuNow.getId());
        assertEquals(Set.of("Reh"), names(neuNow));
        assertEquals(1, suggestions.findByFileNodeIdAndUserId(neu.getId(), "frank").size());
        assertEquals(spaet.getId(), nodes.findBySystemAndAddress("P", WILD + "\\2027\\spaet.jpg").getId());

        // Tags des Dateisystems selbst am Ordner in P, Sperre gilt in P
        assertEquals(Set.of("Reh", "Kamera"), names(nodes.findById(twin.getId()).orElseThrow()));
        assertTrue(locks.findBySystemAndAddress("P", WILD + "\\2027").isPresent());
        assertTrue(locks.findBySystem("WildKamera").isEmpty());

        // Baum: Verknüpfung oben, ohne Kinder; im Ordner in P alles einmal
        VFSNode linkNode = tree.getRoots().stream().filter(TreeService::isLink).findFirst().orElseThrow();
        assertEquals(wild.getId(), linkNode.getFileNode().getId());
        assertTrue(linkNode.getName().startsWith("🔗"));
        assertTrue(tree.getChildren(linkNode).isEmpty());
        assertFalse(tree.hasChildren(linkNode));
        assertEquals(3, tree.getChildren(new VFSNode<>(nodes.findBySystemAndAddress("P", WILD + "\\2026"))).size());
        assertTrue(merge.container(link).isEmpty(), "eine Verknüpfung hängt man nicht noch einmal ein");
    }

    @Test
    void fehlendeEbenenWerdenAngelegt() {
        FileSystem wild = root("WildKamera", WILD);
        image("WildKamera", WILD + "\\reh.jpg", reh);
        FileSystem p = root("P", "P:\\"); // noch nichts gescannt, Laufwerk hier nicht da
        em.flush();

        Result result = merge.merge(wild, p, n -> { });

        assertEquals(0, result.merged());
        assertEquals(1, result.moved());
        assertNotNull(nodes.findBySystemAndAddress("P", "P:\\Shared Pictures"));
        FileNode twin = nodes.findBySystemAndAddress("P", WILD);
        assertEquals("directory", twin.getType());
        assertEquals(Set.of("Reh"), names(nodes.findBySystemAndAddress("P", WILD + "\\reh.jpg")));
    }

    @Test
    void schreibweiseWieImAeusserenDateisystem() {
        FileSystem wild = root("WildKamera", "p:\\shared pictures\\wildkamera");
        image("WildKamera", "p:\\shared pictures\\wildkamera\\reh.jpg", reh);
        FileSystem p = root("P", "P:\\");
        dir("P", "P:\\Shared Pictures");
        dir("P", WILD);
        em.flush();

        merge.merge(wild, p, n -> { });

        assertNotNull(nodes.findBySystemAndAddress("P", WILD + "\\reh.jpg"));
        assertEquals(1L, em.createQuery("SELECT COUNT(f) FROM FileNode f WHERE f.system = 'P' "
                + "AND LOWER(f.address) = LOWER(:a)", Long.class).setParameter("a", WILD).getSingleResult(),
                "kein zweiter Ordner in anderer Schreibweise");
    }

    @Test
    void gleicherOrdnerZweimalWirdEinmal() {
        FileSystem eins = root("WildKamera", WILD);
        image("WildKamera", WILD + "\\reh.jpg");
        FileSystem zwei = root("WildKamera (2)", WILD);
        tagged(zwei, kamera);
        image("WildKamera (2)", WILD + "\\reh.jpg", reh);
        em.flush();

        Result result = merge.merge(zwei, eins, n -> { });

        assertFalse(result.link(), "keine Verknüpfung auf sich selbst");
        assertTrue(systems.findById(zwei.getId()).isEmpty());
        assertEquals(Set.of("Reh"), names(nodes.findBySystemAndAddress("WildKamera", WILD + "\\reh.jpg")));
        assertEquals(Set.of("Kamera"), names(nodes.findById(eins.getId()).orElseThrow()));
    }

    @Test
    void scanNachDemEinhaengenLegtNichtsDoppeltAn() throws Exception {
        Path wildDir = Files.createDirectories(dir.resolve("WildKamera"));
        Files.write(wildDir.resolve("notiz.txt"), new byte[] {1});
        FileSystem wild = fileSystems.create("WildKamera", "WildKamera", "system", wildDir.toString(), "", LocalDate.now());
        fileSystems.scanSync(wild);
        FileSystem outer = fileSystems.create("Platte", "Platte", "system", dir.toString(), "", LocalDate.now());
        em.flush();

        merge.merge(wild, outer, n -> { });
        FileNode twin = nodes.findBySystemAndAddress("Platte", wildDir.toString());
        assertNotNull(twin, "der Scan von „Platte“ hat den Ordner gefunden");
        fileSystems.scanSync(twin);
        fileSystems.scanSync(systems.findById(wild.getId()).orElseThrow()); // Verknüpfung: scannt nichts

        assertEquals(1L, em.createQuery("SELECT COUNT(f) FROM FileNode f WHERE f.address = :a", Long.class)
                .setParameter("a", wildDir.resolve("notiz.txt").toString()).getSingleResult());
        assertNull(nodes.findBySystemAndAddress("WildKamera", wildDir.resolve("notiz.txt").toString()));
    }

    private FileSystem root(String name, String address) {
        return fileSystems.create(name, name, "system", address, "", LocalDate.now());
    }

    private FileNode dir(String system, String address) {
        return fileSystems.createDirectory(address.substring(address.lastIndexOf('\\') + 1), system, address, "",
                LocalDate.now());
    }

    private void tagged(FileNode node, Tag... with) {
        FileNode fresh = nodes.findById(node.getId()).orElseThrow();
        for (Tag t : with) fresh.addTag(t);
        nodes.save(fresh);
    }

    private ImageFile image(String system, String address, Tag... with) {
        ImageFile image = new ImageFile();
        image.setSystem(system);
        image.setAddress(address);
        image.setName(address.substring(address.lastIndexOf('\\') + 1));
        image.setType("file");
        image.setSynchDate(LocalDate.now());
        image.setDescription("");
        image.setThumbnail(new byte[] {1, 2, 3});
        for (Tag t : with) image.addTag(t);
        return nodes.save(image);
    }

    private static Set<String> names(FileNode node) {
        return node.getTags().stream().map(Tag::getName).collect(Collectors.toSet());
    }
}
