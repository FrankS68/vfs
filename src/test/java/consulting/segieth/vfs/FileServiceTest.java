package consulting.segieth.vfs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.FileSystem;
import consulting.segieth.vfs.service.FileSystemService;

/**
 * Arbeitet auf einem temporären Verzeichnis statt auf einem echten Laufwerk
 * und auf einer In-Memory-Datenbank (Profil test).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@Transactional
class FileServiceTest {

    private static final String SYSTEM = "Testsystem";

    @Autowired
    FileSystemService service;

    @TempDir
    Path root;

    private String address;

    @BeforeEach
    void legeTestverzeichnisAn() throws IOException {
        Files.createDirectories(root.resolve("Urlaub"));
        Files.createDirectories(root.resolve("Familie"));
        Files.createDirectories(root.resolve("Dokumente").resolve("Steuer"));
        Files.writeString(root.resolve("liesmich.txt"), "Hallo");
        Files.writeString(root.resolve("notizen.txt"), "Welt");
        Files.writeString(root.resolve("Urlaub").resolve("strand.txt"), "nur eine Ebene tiefer");

        address = root.normalize().toString();
        service.create(SYSTEM, SYSTEM, "system", address, "Testverzeichnis", LocalDate.now());
    }

    @Test
    void zaehltVerzeichnisseDerOberstenEbene() {
        FileSystem system = service.getFileSystemByAddress(address);
        assertNotNull(system);
        // Urlaub, Familie, Dokumente - Unterverzeichnisse (Steuer) zählen nicht mit
        assertEquals(3, service.countDirectories(system));
    }

    @Test
    void scanSyncSchreibtVerzeichnisseUndDateienInDieDatenbank() throws IOException {
        FileSystem system = service.getFileSystemByAddress(address);
        assertNotNull(system);

        service.scanSync(system);

        assertEquals("directory", gefunden(root.resolve("Urlaub")).getType());
        assertEquals("directory", gefunden(root.resolve("Dokumente")).getType());
        FileNode datei = gefunden(root.resolve("liesmich.txt"));
        assertEquals("file", datei.getType());
        assertEquals(5L, datei.getFileSize());
    }

    private FileNode gefunden(Path path) {
        FileNode node = service.getBySystemAndAddress(SYSTEM, path.normalize().toString());
        assertNotNull(node, "nicht in der DB: " + path);
        return node;
    }
}
