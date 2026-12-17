package consulting.segieth.vfs.autotag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.ArrayList;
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

import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.FileNodeRepository;
import consulting.segieth.vfs.domain.FileSystem;
import consulting.segieth.vfs.domain.Tag;
import consulting.segieth.vfs.domain.TagRepository;
import consulting.segieth.vfs.service.FileSystemService;

/** Automatische Verschlagwortung eines Ordnerbaums gegen die echte Datenbank. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@Transactional
class AutoTagServiceTest {

    @Autowired AutoTagService autoTags;
    @Autowired FileSystemService fileSystems;
    @Autowired FileNodeRepository nodes;
    @Autowired TagRepository tags;

    @TempDir Path dir;

    @BeforeEach
    void ortsliste() {
        autoTags.usePlaces(new Places(List.of(AutoTagPartsTest.CHANIA, AutoTagPartsTest.HERAKLION)));
    }

    private void copy(String fixture, String target) throws Exception {
        Path to = dir.resolve(target);
        Files.createDirectories(to.getParent());
        Files.copy(AutoTagPartsTest.fixture(fixture), to, StandardCopyOption.REPLACE_EXISTING);
    }

    private Set<String> tagsOf(String relative) {
        FileNode node = nodes.findByAddress(dir.resolve(relative).toString());
        return node.getTags().stream().map(Tag::getFullPath).collect(Collectors.toSet());
    }

    @Test
    void ordnerbaumBekommtTagsAusMetadatenUndOrdnern() throws Exception {
        copy("kreta.jpg", "2019-07 Kreta/DCIM/IMG_0001.jpg");
        copy("ohne-exif.jpg", "Sylt 2018/strand.jpg");
        copy("lied.mp3", "Musik/lied.mp3");
        copy("clip.mp4", "Videos/clip.mp4");
        Files.writeString(dir.resolve("Musik/liste.txt"), "keine Medien");

        FileSystem fs = fileSystems.create("Medien", "Medien", "system", dir.toString(), "", LocalDate.now());
        List<AutoTagService.Result> progress = new ArrayList<>();
        AutoTagService.Result result = autoTags.tag(fs, "frank", false, progress::add);

        assertEquals(4, result.files(), "Bild, Bild, Musik, Video; die Textdatei zählt nicht");
        assertEquals(4, result.taggedFiles());

        assertEquals(Set.of("Datum/2019/07 Juli", "Ort/Griechenland/Chania", "Kamera/Canon EOS 80D",
                        "Ordner/Kreta", "Stichwort/Strand", "Stichwort/Sonnenuntergang"),
                tagsOf("2019-07 Kreta/DCIM/IMG_0001.jpg"));
        assertEquals(Set.of("Datum/2018", "Ordner/Sylt"), tagsOf("Sylt 2018/strand.jpg"));
        assertEquals(Set.of("Musik/Interpret/Die Ärzte", "Musik/Album/Die Bestie in Menschengestalt",
                        "Musik/Genre/Punk"), tagsOf("Musik/lied.mp3"));
        assertEquals(Set.of("Datum/2021/08 August"), tagsOf("Videos/clip.mp4"));

        Tag ort = tags.findRootTagByNameAndOwnerUserId("Ort", "frank").orElseThrow();
        assertFalse(ort.isPublic(), "ohne Häkchen sind die Tags privat");
        assertEquals("frank", ort.getOwnerUserId());
    }

    @Test
    void zweiterLaufVergibtNichtsDoppeltUndBehaeltHandTags() throws Exception {
        copy("kreta.jpg", "Kreta/IMG_0001.jpg");
        FileSystem fs = fileSystems.create("Medien", "Medien", "system", dir.toString(), "", LocalDate.now());

        AutoTagService.Result first = autoTags.tag(fs, "frank", true, r -> {});
        Tag hand = tags.save(new Tag("Lieblingsbild", null, "frank", false));
        FileNode image = nodes.findByAddress(dir.resolve("Kreta/IMG_0001.jpg").toString());
        image.addTag(hand);
        nodes.save(image);
        long tagCount = tags.count();

        AutoTagService.Result second = autoTags.tag(fs, "frank", true, r -> {});

        assertEquals(first.newAssignments(), second.tags());
        assertEquals(0, second.newAssignments(), "nichts doppelt");
        assertEquals(tagCount, tags.count(), "keine neuen Tags");
        assertTrue(tagsOf("Kreta/IMG_0001.jpg").contains("Lieblingsbild"));
        assertTrue(tags.findRootTagByNameAndOwnerUserId("Ort", "frank").orElseThrow().isPublic());
    }

    @Test
    void einzelneDateiUndUnterordner() throws Exception {
        copy("kreta.jpg", "Urlaub/Kreta/IMG_0001.jpg");
        copy("ohne-exif.jpg", "Urlaub/Sylt/IMG_20200102_101010.jpg");
        FileSystem fs = fileSystems.create("Medien", "Medien", "system", dir.toString(), "", LocalDate.now());
        fileSystems.scanSync(fs);
        FileNode urlaub = nodes.findByAddress(dir.resolve("Urlaub").toString());
        fileSystems.scanSync(urlaub);
        FileNode sylt = nodes.findByAddress(dir.resolve("Urlaub/Sylt").toString());

        // nur der Unterordner Sylt; Ordnernamen trotzdem ab der Wurzel des Dateisystems
        AutoTagService.Result result = autoTags.tag(sylt, "frank", false, r -> {});
        assertEquals(1, result.files());
        assertEquals(Set.of("Datum/2020/01 Januar", "Ordner/Urlaub", "Ordner/Sylt"),
                tagsOf("Urlaub/Sylt/IMG_20200102_101010.jpg"));
        assertEquals(null, nodes.findByAddress(dir.resolve("Urlaub/Kreta/IMG_0001.jpg").toString()),
                "Kreta wurde nicht angefasst");
    }
}
