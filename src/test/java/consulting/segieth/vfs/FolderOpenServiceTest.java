package consulting.segieth.vfs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import consulting.segieth.vfs.domain.FileSystem;
import consulting.segieth.vfs.service.FileSystemService;
import consulting.segieth.vfs.service.FolderOpenService;
import consulting.segieth.vfs.service.FolderOpenService.Found;
import consulting.segieth.vfs.service.FolderOpenService.NotFound;
import consulting.segieth.vfs.service.FolderOpenService.NotInVfs;

/** „In VFS öffnen“: Ordner auf der Platte dem Knoten im Baum zuordnen. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@Transactional
class FolderOpenServiceTest {

    @Autowired
    FolderOpenService folders;

    @Autowired
    FileSystemService fileSystems;

    @TempDir
    Path tmp;

    private Path fotos;

    @BeforeEach
    void legeVerzeichnisseAn() throws IOException {
        fotos = tmp.resolve("Fotos");
        Files.createDirectories(fotos.resolve("2024").resolve("Urlaub Rom"));
        Files.createDirectories(tmp.resolve("Anderes"));
        Files.writeString(fotos.resolve("2024").resolve("liesmich.txt"), "x");
        fileSystems.create("Fotos", "Fotos", "system", fotos.toString(), "", LocalDate.now());
    }

    @Test
    void findetTiefenOrdnerUndScanntDieEbenenDorthin() {
        Path rom = fotos.resolve("2024").resolve("Urlaub Rom");

        Found found = assertInstanceOf(Found.class, folders.locate(rom.toString()));

        assertEquals(rom.toString(), found.target().getAddress());
        assertEquals("Fotos", found.target().getSystem());
        // aufzuklappen: Dateisystem, Zwischenebene, Zielordner
        assertEquals(List.of(fotos.toString(), fotos.resolve("2024").toString(), rom.toString()),
                found.addresses());
        // die Zwischenebene ist gescannt, auch die Datei darin
        assertEquals("liesmich.txt",
                fileSystems.getBySystemAndAddress("Fotos", fotos.resolve("2024").resolve("liesmich.txt").toString())
                        .getName());
    }

    @Test
    void dasDateisystemSelbst() {
        Found found = assertInstanceOf(Found.class, folders.locate(fotos.toString()));
        assertEquals(List.of(fotos.toString()), found.addresses());
    }

    @Test
    void verschachtelteDateisystemeNehmenDasInnerste() {
        Path jahr = fotos.resolve("2024");
        fileSystems.create("Fotos 2024", "Fotos 2024", "system", jahr.toString(), "", LocalDate.now());

        Found found = assertInstanceOf(Found.class, folders.locate(jahr.resolve("Urlaub Rom").toString()));

        assertEquals("Fotos 2024", found.target().getSystem());
        assertEquals(List.of(jahr.toString(), jahr.resolve("Urlaub Rom").toString()), found.addresses());
    }

    @Test
    void ordnerAusserhalbUndFehlendeOrdner() {
        NotInVfs outside = assertInstanceOf(NotInVfs.class, folders.locate(tmp.resolve("Anderes").toString()));
        assertEquals(tmp.resolve("Anderes"), outside.folder());

        assertInstanceOf(NotFound.class, folders.locate(tmp.resolve("gibtsnicht").toString()));
        assertInstanceOf(NotFound.class, folders.locate(fotos.resolve("2024").resolve("liesmich.txt").toString()));
        assertInstanceOf(NotFound.class, folders.locate(""));
        assertInstanceOf(NotFound.class, folders.locate(null));
    }

    @Test
    void neuesDateisystemBekommtEindeutigenNamen() throws IOException {
        Path zweitesFotos = Files.createDirectories(tmp.resolve("Anderes").resolve("Fotos"));

        FileSystem added = folders.addFileSystem(zweitesFotos);

        assertEquals("Fotos (2)", added.getName());
        assertEquals("system", added.getType());
        Found found = assertInstanceOf(Found.class, folders.locate(zweitesFotos.toString()));
        assertEquals("Fotos (2)", found.target().getSystem());
    }

    @Test
    void gleicherOrdnerWirdNurEinmalAufgenommen() throws IOException {
        Path ordner = Files.createDirectories(tmp.resolve("Anderes").resolve("WildKamera"));

        FileSystem erstes = folders.addFileSystem(ordner);
        FileSystem zweites = folders.addFileSystem(ordner);

        assertEquals(erstes.getId(), zweites.getId());
        assertEquals("WildKamera", zweites.getName());
    }
}
