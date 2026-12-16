package consulting.segieth.vfs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.FileNodeRepository;
import consulting.segieth.vfs.domain.FileSystem;
import consulting.segieth.vfs.domain.FileVote;
import consulting.segieth.vfs.domain.FileVoteRepository;
import consulting.segieth.vfs.domain.ImageFile;
import consulting.segieth.vfs.domain.Tag;
import consulting.segieth.vfs.domain.TagRepository;
import consulting.segieth.vfs.service.FileSystemRemovalService;
import consulting.segieth.vfs.service.FileSystemRemovalService.Summary;
import consulting.segieth.vfs.service.FileSystemService;
import jakarta.persistence.EntityManager;

/** Dateisystem samt virtuellem Zwilling löschen, Nachbarn bleiben stehen. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@Transactional
class FileSystemRemovalServiceTest {

    private static final String ROOT = "P:\\Shared Pictures\\WildKamera";

    @Autowired FileSystemRemovalService removal;
    @Autowired FileSystemService fileSystems;
    @Autowired FileNodeRepository nodes;
    @Autowired FileVoteRepository votes;
    @Autowired TagRepository tags;
    @Autowired EntityManager em;

    private FileSystem doppelt;
    private Tag reh;

    @BeforeEach
    void legeZwillingeAn() {
        reh = tags.save(new Tag("Reh", null, "frank", true));

        // Original und Duplikat auf denselben Ordner, dazu ein Nachbar mit ähnlichem Namen
        fileSystems.create("WildKamera", "WildKamera", "system", ROOT, "", LocalDate.now());
        doppelt = fileSystems.create("WildKamera (2)", "WildKamera (2)", "system", ROOT, "", LocalDate.now());
        fileSystems.create("WildKamera2", "WildKamera2", "system", ROOT + "2", "", LocalDate.now());

        for (String system : new String[] { "WildKamera", "WildKamera (2)" }) {
            // wie der Scan: Verzeichnisse sind FileSystem-Entities mit type "directory"
            fileSystems.createDirectory("2026", system, ROOT + "\\2026", "", LocalDate.now());
            ImageFile bild = image(system, ROOT + "\\2026\\reh.jpg");
            bild.addTag(reh);
            nodes.save(bild);
            votes.save(new FileVote(bild, "frank", "Frank", FileVote.Vote.KEEP));
        }
        nodes.save(node("WildKamera2", ROOT + "2\\fremd.txt", "fremd.txt", "file"));
        em.flush();
    }

    @Test
    void vorschauZaehltNurDenZwilling() {
        assertEquals(new Summary(2, 1, 1, 1), removal.preview(doppelt));
    }

    @Test
    void loeschtDateisystemUndZwillingSonstNichts() {
        assertEquals(new Summary(2, 1, 1, 1), removal.remove(doppelt));

        assertNull(fileSystems.getBySystemAndAddress("WildKamera (2)", ROOT));
        assertNull(fileSystems.getBySystemAndAddress("WildKamera (2)", ROOT + "\\2026\\reh.jpg"));
        assertNotNull(fileSystems.getBySystemAndAddress("WildKamera", ROOT));
        ImageFile original = (ImageFile) fileSystems.getBySystemAndAddress("WildKamera", ROOT + "\\2026\\reh.jpg");
        assertEquals(1, original.getTags().size());
        assertNotNull(fileSystems.getBySystemAndAddress("WildKamera2", ROOT + "2\\fremd.txt"));
        assertEquals(1, votes.count());
        assertEquals(1, tags.count(), "der Tag selbst bleibt");
    }

    private static FileNode node(String system, String address, String name, String type) {
        FileNode node = new FileNode(system, address, name);
        node.setType(type);
        node.setSynchDate(LocalDate.now());
        node.setDescription("");
        return node;
    }

    private static ImageFile image(String system, String address) {
        ImageFile image = new ImageFile();
        image.setSystem(system);
        image.setAddress(address);
        image.setName(address.substring(address.lastIndexOf('\\') + 1));
        image.setType("file");
        image.setSynchDate(LocalDate.now());
        image.setDescription("");
        image.setThumbnail(new byte[] { 1, 2, 3 });
        return image;
    }
}
