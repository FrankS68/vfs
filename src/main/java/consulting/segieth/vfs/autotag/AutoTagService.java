package consulting.segieth.vfs.autotag;

import java.nio.file.NoSuchFileException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import consulting.segieth.vfs.autotag.Places.Place;
import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.FileNodeRepository;
import consulting.segieth.vfs.domain.ImageFile;
import consulting.segieth.vfs.domain.Tag;
import consulting.segieth.vfs.domain.TagRepository;
import consulting.segieth.vfs.service.FileSystemService;
import consulting.segieth.vfs.service.TagService;

/**
 * Automatische Verschlagwortung: geht durch einen Ordner und alle Unterordner
 * (noch nicht eingelesene werden dabei eingelesen) und gibt jedem Bild, Video
 * und Musikstück Tags aus Aufnahmedatum, Ort, Kamera, Ordnernamen, eingebetteten
 * Stichwörtern und Musikangaben (siehe {@link TagPaths}).
 * <p>
 * Kann beliebig oft laufen: vorhandene Tags werden wiederverwendet, eine Datei
 * bekommt keinen Tag doppelt, von Hand vergebene Tags bleiben unangetastet.
 */
@Service
public class AutoTagService {

    private static final Logger log = LoggerFactory.getLogger(AutoTagService.class);

    /** Zwischenstand und Ergebnis. */
    public record Result(int files, int taggedFiles, int newAssignments, int tags) {
        public String summary() {
            if (files == 0) return "Keine Bilder, Videos oder Musik gefunden";
            return String.format("%d Dateien angesehen, %d davon mit Tags; %d Tags neu vergeben (%d verschiedene)",
                    files, taggedFiles, newAssignments, tags);
        }
    }

    private final FileSystemService fileSystemService;
    private final FileNodeRepository fileNodes;
    private final TagRepository tagRepository;
    private final TagService tagService;
    private final TransactionTemplate tx;
    private final AtomicBoolean running = new AtomicBoolean();

    /** Für Tests austauschbar; sonst die mitgelieferte GeoNames-Liste. */
    private @Nullable Places places;

    public AutoTagService(FileSystemService fileSystemService, FileNodeRepository fileNodes,
                          TagRepository tagRepository, TagService tagService,
                          PlatformTransactionManager transactionManager) {
        this.fileSystemService = fileSystemService;
        this.fileNodes = fileNodes;
        this.tagRepository = tagRepository;
        this.tagService = tagService;
        this.tx = new TransactionTemplate(transactionManager);
    }

    void usePlaces(Places places) {
        this.places = places;
    }

    public boolean isRunning() {
        return running.get();
    }

    /**
     * Verschlagwortet {@code start} (Ordner, Dateisystem oder eine einzelne Datei).
     * Läuft im aufrufenden Thread; {@code progress} bekommt alle 50 Dateien den Zwischenstand.
     *
     * @throws IllegalStateException wenn schon eine Verschlagwortung läuft
     */
    public Result tag(FileNode start, String ownerUserId, boolean isPublic, Consumer<Result> progress) {
        if (!running.compareAndSet(false, true)) {
            throw new IllegalStateException("Es läuft schon eine automatische Verschlagwortung");
        }
        try {
            return new Run(start, ownerUserId, isPublic, progress).execute();
        } finally {
            running.set(false);
        }
    }

    private Places places() {
        Places p = places;
        return p != null ? p : Places.bundled();
    }

    private final class Run {
        private final FileNode start;
        private final String owner;
        private final boolean isPublic;
        private final Consumer<Result> progress;
        private final String rootAddress;
        private final Map<List<String>, Tag> tagCache = new HashMap<>();
        private final Set<Long> usedTags = new HashSet<>();
        private int files;
        private int taggedFiles;
        private int newAssignments;

        Run(FileNode start, String owner, boolean isPublic, Consumer<Result> progress) {
            this.start = start;
            this.owner = owner;
            this.isPublic = isPublic;
            this.progress = progress;
            this.rootAddress = rootAddressOf(start);
        }

        Result execute() {
            if (start instanceof ImageFile media) {
                tagFile(media);
                return result();
            }
            Deque<FileNode> folders = new ArrayDeque<>();
            folders.push(start);
            while (!folders.isEmpty()) {
                FileNode folder = folders.pop();
                try {
                    fileSystemService.scanSync(folder);
                } catch (NoSuchFileException e) {
                    log.info("Ordner {} gibt es nicht mehr, übersprungen", folder.getAddress());
                    continue;
                }
                for (FileNode child : fileNodes.findDirectChildren(folder.getSystem(), folder.getAddress())) {
                    if ("directory".equals(child.getType())) {
                        folders.push(child);
                    } else if (child instanceof ImageFile media && media.getMediaKind() != null) {
                        tagFile(media);
                    }
                }
            }
            log.info("Automatische Verschlagwortung {}: {}", start.getAddress(), result().summary());
            return result();
        }

        private void tagFile(ImageFile file) {
            files++;
            try {
                MediaFacts facts = MetadataReader.read(file.getPath());
                Place place = facts.hasPosition() ? places().nearest(facts.latitude(), facts.longitude()) : null;
                List<String> folders = FolderWords.foldersBetween(rootAddress, file.getAddress());
                List<List<String>> paths = TagPaths.of(facts, folders, place);
                if (!paths.isEmpty()) {
                    List<Tag> tags = paths.stream().map(this::tagFor).toList();
                    newAssignments += assign(file.getId(), tags);
                    taggedFiles++;
                }
            } catch (RuntimeException e) {
                log.warn("Automatische Tags für {} fehlgeschlagen", file.getAddress(), e);
            }
            if (files % 50 == 0) progress.accept(result());
        }

        /** Tag zu einem Pfad wie Ort/Griechenland/Chania, fehlende Ebenen werden angelegt. */
        private Tag tagFor(List<String> path) {
            Tag cached = tagCache.get(path);
            if (cached != null) return cached;
            Tag parent = path.size() > 1 ? tagFor(path.subList(0, path.size() - 1)) : null;
            Tag tag = tagService.createTag(path.get(path.size() - 1), parent, owner, isPublic);
            tagCache.put(List.copyOf(path), tag);
            return tag;
        }

        /** Hängt die Tags an, die die Datei noch nicht hat; liefert, wie viele neu sind. */
        private int assign(Long fileId, List<Tag> tags) {
            Integer added = tx.execute(status -> {
                Optional<FileNode> found = fileNodes.findById(fileId);
                if (found.isEmpty()) return 0;
                FileNode node = found.get();
                Set<Long> present = new HashSet<>();
                node.getTags().forEach(t -> present.add(t.getId()));
                int n = 0;
                for (Tag tag : tags) {
                    usedTags.add(tag.getId());
                    if (present.add(tag.getId())) {
                        node.getTags().add(tagRepository.getReferenceById(tag.getId()));
                        n++;
                    }
                }
                if (n > 0) fileNodes.save(node);
                return n;
            });
            return added == null ? 0 : added;
        }

        private Result result() {
            return new Result(files, taggedFiles, newAssignments, usedTags.size());
        }
    }

    /** Adresse des Dateisystems, zu dem ein Knoten gehört (dessen Name ist kein Schlagwort). */
    private String rootAddressOf(FileNode node) {
        if ("system".equals(node.getType())) return node.getAddress();
        return fileNodes.findAllByType("system").stream()
                .filter(fs -> fs.getSystem().equals(node.getSystem()))
                .map(FileNode::getAddress)
                .findFirst()
                .orElse(node.getAddress());
    }
}
