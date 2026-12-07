package consulting.segieth.vfs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import consulting.segieth.vfs.domain.ImageFile;
import consulting.segieth.vfs.domain.ImageRepository;
import consulting.segieth.vfs.service.ImageService;

/** Suche, Zählung und seitenweises Laden, wie sie die lazy Image List nutzt. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@Transactional
class ImageServiceTest {

    @Autowired
    ImageService service;

    @Autowired
    ImageRepository repository;

    @BeforeEach
    void legeBilderAn() {
        bild("strand.jpg", "/fotos/Urlaub 2024/strand.jpg");
        bild("berg.jpg", "/fotos/Urlaub 2024/berg.jpg");
        bild("oma.jpg", "/fotos/Familie/oma.jpg");
    }

    @Test
    void zaehltTrefferDerSuche() {
        assertEquals(3, service.countImages(""));
        assertEquals(3, service.countImages(null));
        assertEquals(2, service.countImages("urlaub"));
        assertEquals(2, service.countImages("URLAUB"));  // ohne Groß-/Kleinschreibung
        assertEquals(1, service.countImages("oma"));
        assertEquals(0, service.countImages("gibtsnicht"));
    }

    @Test
    void laedtSeitenweiseUndSortiert() {
        Sort sort = Sort.by("name").and(Sort.by("id"));

        Slice<ImageFile> seite1 = service.findImages("", PageRequest.of(0, 2, sort));
        assertEquals(List.of("berg.jpg", "oma.jpg"), namen(seite1));
        assertTrue(seite1.hasNext());

        Slice<ImageFile> seite2 = service.findImages("", PageRequest.of(1, 2, sort));
        assertEquals(List.of("strand.jpg"), namen(seite2));
        assertFalse(seite2.hasNext());
    }

    @Test
    void suchtUndSortiertAbsteigend() {
        Slice<ImageFile> treffer = service.findImages("urlaub",
                PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "name")));
        assertEquals(List.of("strand.jpg", "berg.jpg"), namen(treffer));
    }

    private void bild(String name, String address) {
        ImageFile image = new ImageFile();
        image.setName(name);
        image.setSystem("Test");
        image.setAddress(address);
        image.setType("image");
        image.setDescription("width 10 height 10");
        image.setSynchDate(LocalDate.now());
        repository.save(image);
    }

    private static List<String> namen(Slice<ImageFile> slice) {
        return slice.getContent().stream().map(ImageFile::getName).toList();
    }
}
