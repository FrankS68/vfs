package consulting.segieth.vfs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.TimeUnit;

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
import consulting.segieth.vfs.service.FileSystemService;
import consulting.segieth.vfs.service.FileSystemService.ScanResult;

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

    @Autowired
    FileNodeRepository repository;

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

    @Test
    void scanLaeuftImHintergrundOhneUi() throws Exception {
        FileSystem system = service.getFileSystemByAddress(address);

        // ohne UI und View: darf nicht mit NullPointerException enden
        ScanResult result = service.scan(null, null, system).get(30, TimeUnit.SECONDS);

        assertEquals(3, result.newDirectories());   // Urlaub, Familie, Dokumente
        assertEquals(2, result.newFiles());         // liesmich.txt, notizen.txt
        assertEquals("directory", gefunden(root.resolve("Familie")).getType());
        assertEquals(4L, gefunden(root.resolve("notizen.txt")).getFileSize());

        // zweiter Scan legt nichts doppelt an
        ScanResult again = service.scan(null, null, system).get(30, TimeUnit.SECONDS);
        assertEquals(0, again.newDirectories());
        assertEquals(0, again.newFiles());
    }

    @Test
    void scanEinesFehlendenVerzeichnissesMeldetSichSofort() {
        FileSystem fehlt = service.create("Fehlt", "Fehlt", "system",
                root.resolve("gibt-es-nicht").toString(), "", LocalDate.now());
        assertThrows(NoSuchFileException.class, () -> service.scan(null, null, fehlt));
    }

    @Test
    void direkteKinderOhneEnkel() throws IOException {
        FileSystem system = service.getFileSystemByAddress(address);
        service.scanSync(system);
        service.scanSync(gefunden(root.resolve("Urlaub")));
        service.scanSync(gefunden(root.resolve("Dokumente")));
        String prefix = address + java.io.File.separator;

        // Urlaub/strand.txt und Dokumente/Steuer sind Enkel, keine Kinder
        assertEquals(List.of("Dokumente", "Familie", "Urlaub", "liesmich.txt", "notizen.txt"),
                namen(repository.findDirectChildren(SYSTEM, prefix)));
        assertEquals(5, repository.countDirectChildren(SYSTEM, prefix));
        assertEquals(2, repository.countDirectFiles(SYSTEM, prefix));
        assertEquals(List.of("strand.txt"),
                namen(repository.findDirectChildren(SYSTEM, prefix + "Urlaub" + java.io.File.separator)));
    }

    @Test
    void direkteKinderMitWindowsPfaden() {
        service.create("P", "Win", "system", "P:\\", "", LocalDate.now());
        service.create("Fotos", "Win", "directory", "P:\\Fotos", "", LocalDate.now());
        service.create("a.txt", "Win", "file", "P:\\a.txt", "", LocalDate.now());
        service.create("2024", "Win", "directory", "P:\\Fotos\\2024", "", LocalDate.now());
        service.create("b.txt", "Win", "file", "P:\\Fotos\\2024\\b.txt", "", LocalDate.now());

        assertEquals(List.of("Fotos", "a.txt"), namen(repository.findDirectChildren("Win", "P:\\")));
        assertEquals(1, repository.countDirectFiles("Win", "P:\\"));
        assertEquals(List.of("2024"), namen(repository.findDirectChildren("Win", "P:\\Fotos\\")));
    }

    private static List<String> namen(List<FileNode> nodes) {
        return nodes.stream().map(FileNode::getName).sorted().toList();
    }

    private FileNode gefunden(Path path) {
        FileNode node = service.getBySystemAndAddress(SYSTEM, path.normalize().toString());
        assertNotNull(node, "nicht in der DB: " + path);
        return node;
    }
}
