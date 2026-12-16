package consulting.segieth.vfs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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
import consulting.segieth.vfs.service.FileSystemService;
import consulting.segieth.vfs.service.ImageService;
import consulting.segieth.vfs.service.MediaMigration;
import jakarta.persistence.EntityManager;

/** Videos und Musik: Scan nach Endung, Galerie-Knopf, Übernahme alter Einträge. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@Transactional
class MediaTest {

    @Autowired FileSystemService fileSystems;
    @Autowired ImageService images;
    @Autowired MediaMigration migration;
    @Autowired FileNodeRepository nodes;
    @Autowired FileVoteRepository votes;
    @Autowired TagRepository tags;
    @Autowired EntityManager em;

    @Test
    void scanErkenntVideoUndMusik(@TempDir Path dir) throws Exception {
        Path clip = Files.write(dir.resolve("Urlaub.MP4"), new byte[] { 0, 0, 0, 0x18 });
        Path song = Files.write(dir.resolve("Lied.mp3"), new byte[] { 'I', 'D', '3' });
        Path text = Files.writeString(dir.resolve("notiz.txt"), "hallo");

        FileNode video = fileSystems.createFile("Urlaub.MP4", "Medien", clip.toString(), "", LocalDate.now());
        FileNode audio = fileSystems.createFile("Lied.mp3", "Medien", song.toString(), "", LocalDate.now());
        FileNode plain = fileSystems.createFile("notiz.txt", "Medien", text.toString(), "", LocalDate.now());

        assertTrue(assertInstanceOf(ImageFile.class, video).isVideo());
        assertEquals("video", video.getType());
        assertTrue(assertInstanceOf(ImageFile.class, audio).isAudio());
        assertFalse(plain instanceof ImageFile);
        assertEquals("file", plain.getType());
        assertTrue(images.hasImagesUnder(dir.toString()), "Ordner mit Medien bekommt den Galerie-Knopf");
    }

    @Test
    void alteDateiEintraegeWerdenMedienMitTagsUndBewertung() {
        Tag urlaub = tags.save(new Tag("Urlaub", null, "frank", true));
        FileSystem alt = fileSystems.create("Film.mov", "Medien", "file", "M:\\Filme\\Film.mov", "", LocalDate.now());
        alt.addTag(urlaub);
        nodes.save(alt);
        votes.save(new FileVote(alt, "frank", "Frank", FileVote.Vote.KEEP));
        fileSystems.create("liste.txt", "Medien", "file", "M:\\Filme\\liste.txt", "", LocalDate.now());
        em.flush();
        Long id = alt.getId();

        assertEquals(1, migration.convertPlainFilesToMedia());
        em.clear();

        ImageFile film = assertInstanceOf(ImageFile.class, em.find(FileNode.class, id));
        assertTrue(film.isVideo());
        assertEquals("M:\\Filme\\Film.mov", film.getAddress());
        assertEquals(1, film.getTags().size());
        assertEquals(id, votes.findAll().get(0).getFileNode().getId());
        assertEquals("file", fileSystems.getBySystemAndAddress("Medien", "M:\\Filme\\liste.txt").getType());
        assertEquals(0, migration.convertPlainFilesToMedia(), "zweiter Lauf ändert nichts");
    }
}
