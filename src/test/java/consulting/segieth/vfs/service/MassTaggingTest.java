package consulting.segieth.vfs.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.FileNodeRepository;
import consulting.segieth.vfs.domain.ImageFile;
import consulting.segieth.vfs.domain.MediaKind;
import consulting.segieth.vfs.domain.Tag;
import consulting.segieth.vfs.domain.TagRepository;
import jakarta.persistence.EntityManager;

/** Massen-Taggen: viele Dateien auf einmal, Tags am Ordner, Filter „ohne Tags“. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@Transactional
class MassTaggingTest {

    @Autowired FileSystemService fileSystems;
    @Autowired ImageService images;
    @Autowired TagService tagService;
    @Autowired TagRepository tags;
    @Autowired FileNodeRepository nodes;
    @Autowired EntityManager em;

    private ImageFile media(String address) {
        String name = address.substring(address.lastIndexOf('\\') + 1);
        return images.createMedia(MediaKind.VIDEO, name, "M", address, LocalDate.now());
    }

    private FileNode folder(String address) {
        return fileSystems.create(address.substring(address.lastIndexOf('\\') + 1), "M", "directory",
                address, "", LocalDate.now());
    }

    private Set<String> names(List<ImageFile> files) {
        return files.stream().map(FileNode::getName).collect(Collectors.toSet());
    }

    @Test
    void vieleDateienAufEinmalTaggenZaehlenUndEntfernen() {
        ImageFile a = media("M:\\Fotos\\a.mp4");
        ImageFile b = media("M:\\Fotos\\b.mp4");
        ImageFile c = media("M:\\Fotos\\c.mp4");
        Tag urlaub = tags.save(new Tag("Urlaub", null, "frank", false));

        assertEquals(2, tagService.addTagToAll(List.of(a, b), urlaub));
        assertEquals(1, tagService.addTagToAll(List.of(a, b, c), urlaub), "a und b haben ihn schon");
        em.flush();
        em.clear();
        assertEquals(1, nodes.findById(a.getId()).orElseThrow().getTags().size(), "nicht doppelt");
        assertEquals(Map.of(urlaub.getId(), 3L), tagService.countTags(List.of(a, b, c)));

        assertEquals(2, tagService.removeTagFromAll(List.of(a, b), urlaub));
        em.flush();
        em.clear();
        assertEquals(Map.of(urlaub.getId(), 1L), tagService.countTags(List.of(a, b, c)));
    }

    @Test
    void tagAmOrdnerGiltFuerAllesDarin() {
        FileNode kreta = folder("M:\\Fotos\\Kreta");
        ImageFile drin = media("M:\\Fotos\\Kreta\\strand.mp4");
        ImageFile tiefer = media("M:\\Fotos\\Kreta\\Tag 2\\berg.mp4");
        ImageFile nachbar = media("M:\\Fotos\\Kreta2\\falsch.mp4");
        ImageFile direkt = media("M:\\Fotos\\Sylt\\duene.mp4");
        Tag urlaub = tags.save(new Tag("Urlaub", null, "frank", false));
        tagService.addTagToAll(List.of(kreta, direkt), urlaub);
        em.flush();

        assertEquals(Set.of("strand.mp4", "berg.mp4", "duene.mp4"),
                names(images.findByTag(urlaub.getId(), Pageable.unpaged()).getContent()),
                "Kreta2 liegt nicht in Kreta");

        assertTrue(tagService.getInheritedTags(tiefer, null).isEmpty(), "private Tags sieht nur der Besitzer");
        assertTrue(tagService.getInheritedTags(nachbar, null).isEmpty());
        assertTrue(tagService.getInheritedTags(direkt, null).isEmpty(), "eigene Tags zählen nicht als geerbt");
    }

    @Test
    void geerbteOeffentlicheTags() {
        FileNode kreta = folder("M:\\Fotos\\Kreta");
        ImageFile tiefer = media("M:\\Fotos\\Kreta\\Tag 2\\berg.mp4");
        Tag oeffentlich = tags.save(new Tag("Griechenland", null, "frank", true));
        tagService.addTagToAll(List.of(kreta), oeffentlich);
        em.flush();
        assertEquals(List.of("Griechenland"),
                tagService.getInheritedTags(tiefer, null).stream().map(Tag::getName).toList());
    }

    @Test
    void nurOhneTags() {
        FileNode kreta = folder("M:\\Fotos\\Kreta");
        media("M:\\Fotos\\Kreta\\strand.mp4");
        ImageFile getaggt = media("M:\\Fotos\\Sylt\\duene.mp4");
        media("M:\\Fotos\\Sylt\\meer.mp4");
        Tag urlaub = tags.save(new Tag("Urlaub", null, "frank", false));
        tagService.addTagToAll(List.of(kreta, getaggt), urlaub);
        em.flush();

        assertEquals(Set.of("meer.mp4"),
                names(images.findUntaggedByFolder("M:\\Fotos", Pageable.unpaged()).getContent()));
        assertEquals(Set.of("meer.mp4"),
                names(images.findUntaggedImages("", Pageable.unpaged()).getContent().stream()
                        .filter(i -> i.getAddress().startsWith("M:\\")).toList()));
    }

    @Test
    void vorfahrenEinerAdresse() {
        assertTrue(TagService.ancestorAddresses("D:\\Fotos\\Kreta\\a.jpg")
                .containsAll(List.of("D:\\Fotos\\Kreta", "D:\\Fotos", "D:", "D:\\")));
        assertTrue(TagService.ancestorAddresses("/home/frank/a.jpg")
                .containsAll(List.of("/home/frank", "/home", "/")));
    }
}
