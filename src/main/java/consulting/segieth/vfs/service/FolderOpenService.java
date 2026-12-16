package consulting.segieth.vfs.service;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.FileSystem;
import consulting.segieth.vfs.domain.FileSystemRepository;

/**
 * Findet zu einem Ordner auf der Platte den Knoten im VFS-Baum, für
 * „In VFS öffnen“ im Windows-Explorer ({@code /?open=<pfad>}).
 * <p>
 * Gesucht wird das Dateisystem, in dem der Ordner liegt (bei verschachtelten das
 * innerste). Die Ebenen vom Dateisystem bis zum Ordner werden dabei gescannt,
 * soweit noch nicht geschehen, genau wie beim Aufklappen im Tree.
 */
@Service
public class FolderOpenService {

    private static final Logger log = LoggerFactory.getLogger(FolderOpenService.class);

    public sealed interface Result permits Found, NotInVfs, NotFound {
    }

    /**
     * Der Ordner liegt in einem Dateisystem.
     *
     * @param target    Knoten des Ordners (oder der tiefste erreichbare darüber)
     * @param addresses Adressen vom Dateisystem bis einschließlich {@code target}, zum Aufklappen
     */
    public record Found(FileNode target, List<String> addresses) implements Result {
    }

    /** Der Ordner existiert, gehört aber zu keinem Dateisystem in VFS. */
    public record NotInVfs(Path folder) implements Result {
    }

    /** Kein Ordner unter diesem Pfad. */
    public record NotFound(String path) implements Result {
    }

    private final FileSystemRepository fileSystemRepository;
    private final FileSystemService fileSystemService;

    public FolderOpenService(FileSystemRepository fileSystemRepository, FileSystemService fileSystemService) {
        this.fileSystemRepository = fileSystemRepository;
        this.fileSystemService = fileSystemService;
    }

    public Result locate(String rawPath) {
        Path folder = toFolder(rawPath).orElse(null);
        if (folder == null) {
            return new NotFound(rawPath);
        }
        Optional<FileSystem> fileSystem = fileSystemRepository.findAllByType("system").stream()
                .filter(fs -> pathOf(fs).filter(folder::startsWith).isPresent())
                .max(Comparator.comparingInt(fs -> pathOf(fs).get().getNameCount()));
        return fileSystem.<Result>map(fs -> walk(fs, folder)).orElseGet(() -> new NotInVfs(folder));
    }

    /**
     * Nimmt einen Ordner als neues Dateisystem auf; ist er schon eines, bleibt es
     * bei dem vorhandenen. Der Name ist der Ordnername,
     * bei Namensgleichheit mit Zähler („Fotos (2)“), weil der Name als Schlüssel
     * ({@code system}) der Knoten dient.
     */
    public synchronized FileSystem addFileSystem(Path folder) {
        Path normalized = folder.toAbsolutePath().normalize();
        // Schon eingetragen (z.B. Doppelklick, zweiter Tab): das vorhandene nehmen
        Optional<FileSystem> existing = fileSystemRepository.findAllByType("system").stream()
                .filter(fs -> pathOf(fs).filter(normalized::equals).isPresent())
                .findFirst();
        if (existing.isPresent()) {
            log.info("{} ist schon Dateisystem {}", normalized, existing.get().getSystem());
            return existing.get();
        }
        String base = normalized.getFileName() != null ? normalized.getFileName().toString() : normalized.toString();
        Set<String> taken = fileSystemRepository.findAllByType("system").stream()
                .map(FileNode::getSystem)
                .collect(Collectors.toSet());
        String name = base;
        for (int i = 2; taken.contains(name); i++) {
            name = base + " (" + i + ")";
        }
        log.info("Neues Dateisystem {} für {}", name, normalized);
        return fileSystemService.create(name, name, "system", normalized.toString(), "", LocalDate.now());
    }

    private Found walk(FileSystem fileSystem, Path folder) {
        Path current = Paths.get(fileSystem.getAddress()).normalize();
        FileNode node = fileSystem;
        List<String> addresses = new ArrayList<>(List.of(fileSystem.getAddress()));
        for (Path name : current.relativize(folder)) {
            if (name.toString().isEmpty()) {
                continue; // Ordner ist das Dateisystem selbst: relativize liefert ""
            }
            current = current.resolve(name.toString());
            FileNode child = findOrScanChild(node, current.toString());
            if (child == null) {
                break; // z.B. kein Zugriff: so tief öffnen wie möglich
            }
            node = child;
            addresses.add(child.getAddress());
        }
        return new Found(node, addresses);
    }

    /** Kind aus der DB; fehlt es, die Ebene (nach)scannen, wie es der Tree beim Aufklappen tut. */
    private FileNode findOrScanChild(FileNode parent, String address) {
        FileNode child = fileSystemService.getBySystemAndAddress(parent.getSystem(), address);
        if (child != null) {
            return child;
        }
        try {
            fileSystemService.scanSync(parent);
        } catch (NoSuchFileException e) {
            return null;
        }
        return fileSystemService.getBySystemAndAddress(parent.getSystem(), address);
    }

    private static Optional<Path> toFolder(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return Optional.empty();
        }
        try {
            Path path = Paths.get(rawPath.trim()).toAbsolutePath().normalize();
            return Files.isDirectory(path) ? Optional.of(path) : Optional.empty();
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
    }

    /** Pfad eines Dateisystems; nur absolute Pfade lassen sich zuordnen. */
    private static Optional<Path> pathOf(FileSystem fileSystem) {
        try {
            Path path = Paths.get(fileSystem.getAddress()).normalize();
            return path.isAbsolute() ? Optional.of(path) : Optional.empty();
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
    }
}
