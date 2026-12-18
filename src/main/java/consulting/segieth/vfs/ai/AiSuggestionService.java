package consulting.segieth.vfs.ai;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import consulting.segieth.vfs.ai.TagSuggestion.Status;
import consulting.segieth.vfs.ai.VisionClient.AiException;
import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.FileNodeRepository;
import consulting.segieth.vfs.domain.ImageFile;
import consulting.segieth.vfs.domain.ImageRepository;
import consulting.segieth.vfs.domain.Tag;
import consulting.segieth.vfs.domain.TagRepository;
import consulting.segieth.vfs.service.TagService;

/**
 * KI-Vorschläge zum Verschlagworten (Stufe 3): schickt verkleinerte Bilder an
 * das Modell, das der Benutzer in seinen {@link AiSettings} eingetragen hat,
 * und legt die Antworten als {@link TagSuggestion} ab. Vergeben wird erst,
 * wenn der Benutzer einen Vorschlag übernimmt.
 */
@Service
public class AiSuggestionService {

    private static final Logger log = LoggerFactory.getLogger(AiSuggestionService.class);

    /** Nach so vielen Fehlschlägen hintereinander lohnt sich kein weiterer Versuch. */
    static final int MAX_FAILURES_IN_A_ROW = 5;

    /** Abbruchgrund, wenn der Benutzer „Stoppen“ gedrückt hat. */
    public static final String STOPPED = "vom Benutzer gestoppt";

    /** Ergebnis eines Laufs. */
    public record RunResult(int asked, int withSuggestions, int suggestions, int unreadable, int failed,
                            @Nullable String abortReason) {
        public String summary() {
            StringBuilder s = new StringBuilder();
            s.append(asked).append(asked == 1 ? " Bild" : " Bilder").append(" angesehen, ")
             .append(suggestions).append(" Vorschläge für ").append(withSuggestions).append(withSuggestions == 1 ? " Bild" : " Bilder");
            if (unreadable > 0) s.append("; ").append(unreadable).append(" nicht lesbar (z. B. HEIC)");
            if (failed > 0) s.append("; ").append(failed).append(" fehlgeschlagen");
            if (abortReason != null) s.append(". Abgebrochen: ").append(abortReason);
            return s.toString();
        }
    }

    /** Ein vorgeschlagener Tag-Pfad mit der Zahl der Bilder; {@code exists}: den Tag gibt es schon. */
    public record PathCount(String path, long count, boolean exists) {}

    /** Wartet zwischen Versuchen; in Tests ersetzbar. */
    interface Sleeper {
        void sleep(Duration d) throws InterruptedException;
    }

    private final AiSettingsRepository settingsRepository;
    private final TagSuggestionRepository suggestions;
    private final AiAnalysisRepository analyses;
    private final ImageRepository images;
    private final FileNodeRepository fileNodes;
    private final TagRepository tagRepository;
    private final TagService tagService;
    private final TransactionTemplate tx;
    private final AtomicBoolean running = new AtomicBoolean();
    private volatile boolean cancelRequested;
    private VisionClient client = new VisionClient();
    private Sleeper sleeper = d -> Thread.sleep(d.toMillis());

    public AiSuggestionService(AiSettingsRepository settingsRepository, TagSuggestionRepository suggestions,
                               AiAnalysisRepository analyses, ImageRepository images, FileNodeRepository fileNodes,
                               TagRepository tagRepository, TagService tagService,
                               PlatformTransactionManager transactionManager) {
        this.settingsRepository = settingsRepository;
        this.suggestions = suggestions;
        this.analyses = analyses;
        this.images = images;
        this.fileNodes = fileNodes;
        this.tagRepository = tagRepository;
        this.tagService = tagService;
        this.tx = new TransactionTemplate(transactionManager);
    }

    void useClient(VisionClient client, Sleeper sleeper) {
        this.client = client;
        this.sleeper = sleeper;
    }

    // ── Einstellungen ────────────────────────────────────────────

    /** Gespeicherte Einstellungen, sonst frische mit Mistral als Vorlage (noch nicht gespeichert). */
    @Transactional(readOnly = true)
    public AiSettings settingsFor(String userId) {
        return settingsRepository.findByUserId(userId).orElseGet(() -> new AiSettings(userId));
    }

    /** Speichert; {@code newApiKey} leer lässt den gespeicherten Schlüssel, wie er ist. */
    @Transactional
    public AiSettings save(AiSettings settings, @Nullable String newApiKey) {
        if (newApiKey != null && !newApiKey.isBlank()) settings.setApiKey(newApiKey.strip());
        return settingsRepository.save(settings);
    }

    @Transactional
    public void forgetApiKey(String userId) {
        settingsRepository.findByUserId(userId).ifPresent(s -> {
            s.setApiKey(null);
            settingsRepository.save(s);
        });
    }

    /** „Verbindung testen“: ein kleines Testbild; liefert die Antwort des Modells oder wirft {@link AiException}. */
    public String test(AiConfig config) {
        return client.ask(config, SuggestionPrompt.system(),
                "Was ist auf diesem Testbild zu sehen? Antworte mit JSON {\"tags\": [\"…\"]}, auf Deutsch.",
                PreviewImage.testImage());
    }

    // ── Vorschläge holen ─────────────────────────────────────────

    public boolean isRunning() {
        return running.get();
    }

    /** Bittet den laufenden Lauf, nach dem aktuellen Bild aufzuhören. */
    public void cancel() {
        cancelRequested = true;
    }

    /**
     * Bilder, die ein Lauf ab {@code start} ansehen würde: ein Bild selbst oder alle Bilder
     * unter dem Ordner, die VFS schon kennt; ohne die schon angesehenen, außer {@code again}.
     */
    @Transactional(readOnly = true)
    public List<Long> candidates(FileNode start, String userId, boolean again) {
        List<Long> ids;
        if (start instanceof ImageFile image) {
            ids = image.isPicture() ? List.of(image.getId()) : List.of();
        } else {
            String address = start.getAddress();
            String sep = address.contains("\\") ? "\\" : "/";
            String prefix = address.endsWith("\\") || address.endsWith("/") ? address : address + sep;
            ids = images.findPictureIdsUnder(start.getSystem(), prefix);
        }
        return again ? ids : withoutAnalyzed(ids, userId);
    }

    /** Ausgewählte Dateien: nur Bilder; ohne die schon angesehenen, außer {@code again}. */
    @Transactional(readOnly = true)
    public List<Long> candidates(Collection<? extends FileNode> nodes, String userId, boolean again) {
        List<Long> ids = nodes.stream()
                .filter(n -> n instanceof ImageFile i && i.isPicture())
                .map(FileNode::getId)
                .distinct()
                .toList();
        return again ? ids : withoutAnalyzed(ids, userId);
    }

    private List<Long> withoutAnalyzed(List<Long> ids, String userId) {
        if (ids.isEmpty()) return ids;
        Set<Long> done = new HashSet<>();
        for (int i = 0; i < ids.size(); i += 1000) {
            done.addAll(analyses.findAnalyzedIds(userId, ids.subList(i, Math.min(ids.size(), i + 1000))));
        }
        return ids.stream().filter(id -> !done.contains(id)).toList();
    }

    /**
     * Fragt die KI zu jedem Bild und speichert die Vorschläge. Läuft im aufrufenden Thread.
     *
     * @throws IllegalStateException wenn schon ein Lauf läuft oder die Einstellungen fehlen
     */
    public RunResult suggest(List<Long> imageIds, String userId, Consumer<String> progress) {
        AiSettings settings = settingsFor(userId);
        if (!settings.isComplete()) throw new IllegalStateException("Erst die KI-Einstellungen ausfüllen");
        if (!running.compareAndSet(false, true)) throw new IllegalStateException("Es läuft schon ein KI-Lauf");
        cancelRequested = false;
        try {
            return new Run(settings.toConfig(), Math.max(1, settings.getMaxTags()), userId, progress).execute(imageIds);
        } finally {
            running.set(false);
        }
    }

    private final class Run {
        private final AiConfig config;
        private final int maxTags;
        private final String userId;
        private final Consumer<String> progress;
        private final List<String> vocabulary;
        private int asked, withSuggestions, count, unreadable, failed, failuresInARow;

        Run(AiConfig config, int maxTags, String userId, Consumer<String> progress) {
            this.config = config;
            this.maxTags = maxTags;
            this.userId = userId;
            this.progress = progress;
            Set<String> paths = new LinkedHashSet<>();
            tagRepository.findAllForUser(userId).forEach(t -> paths.add(t.getFullPath()));
            // auch schon vorgeschlagene, damit ein Lauf bei „Motiv/Strand“ bleibt und nicht „Motiv/Strände“ erfindet
            suggestions.countByPath(userId, Status.OPEN).forEach(r -> paths.add((String) r[0]));
            this.vocabulary = new ArrayList<>(SuggestionPrompt.vocabulary(paths));
        }

        RunResult execute(List<Long> ids) {
            int total = ids.size();
            for (int i = 0; i < total; i++) {
                if (cancelRequested) return result(STOPPED);
                progress.accept((i + 1) + " / " + total + " Bilder …");
                String abort = one(ids.get(i));
                if (abort != null) return result(abort);
            }
            log.info("KI-Vorschläge ({}): {}", config.host(), result(null).summary());
            return result(null);
        }

        /** @return Grund zum Abbrechen, sonst {@code null} */
        private @Nullable String one(Long id) {
            Optional<ImageFile> found = images.findById(id);
            if (found.isEmpty() || !found.get().isPicture()) return null;
            ImageFile image = found.get();
            byte[] jpeg;
            try {
                jpeg = PreviewImage.of(image.getPath());
            } catch (Exception e) {
                jpeg = null;
            }
            if (jpeg == null) {
                unreadable++;
                return null;
            }
            String answer;
            try {
                answer = askWithRetries(jpeg);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return "unterbrochen";
            } catch (AiException e) {
                boolean fatal = e.kind() == AiException.Kind.AUTH
                        || (e.kind() == AiException.Kind.REJECTED && asked == 0);
                if (fatal) return e.getMessage();
                failed++;
                log.warn("KI-Vorschlag für {} fehlgeschlagen: {}", image.getAddress(), e.getMessage());
                if (++failuresInARow >= MAX_FAILURES_IN_A_ROW) return e.getMessage();
                return null;
            }
            failuresInARow = 0;
            asked++;
            List<String> paths = SuggestionPrompt.parse(answer, vocabulary, maxTags);
            int added = store(image.getId(), paths);
            if (added > 0) {
                withSuggestions++;
                count += added;
            }
            for (String p : paths) if (!vocabulary.contains(p)) vocabulary.add(p);
            return null;
        }

        private String askWithRetries(byte[] jpeg) throws InterruptedException {
            String question = SuggestionPrompt.question(vocabulary, maxTags);
            int attempt = 0;
            while (true) {
                try {
                    return client.ask(config, SuggestionPrompt.system(), question, jpeg);
                } catch (AiException e) {
                    boolean retry = (e.kind() == AiException.Kind.RATE_LIMIT && attempt < 5)
                            || (e.kind() == AiException.Kind.TEMPORARY && attempt < 2);
                    if (!retry || cancelRequested) throw e;
                    Duration wait = e.retryAfter().orElse(Duration.ofSeconds(2L << attempt));
                    progress.accept(e.kind() == AiException.Kind.RATE_LIMIT
                            ? "Anbieter bremst, warte " + wait.toSeconds() + " s …"
                            : "Fehler, neuer Versuch in " + wait.toSeconds() + " s …");
                    sleeper.sleep(wait);
                    attempt++;
                }
            }
        }

        /** Speichert neue Vorschläge (ohne vorhandene Tags, verworfene und schon offene); merkt die Datei als angesehen. */
        private int store(Long fileId, List<String> paths) {
            Integer added = tx.execute(status -> {
                Optional<FileNode> node = fileNodes.findById(fileId);
                if (node.isEmpty()) return 0;
                Set<String> skip = new HashSet<>();
                node.get().getTags().forEach(t -> skip.add(t.getFullPath().toLowerCase(Locale.ROOT)));
                suggestions.findByFileNodeIdAndUserId(fileId, userId)
                        .forEach(s -> skip.add(s.getPath().toLowerCase(Locale.ROOT)));
                int n = 0;
                for (String p : paths) {
                    if (skip.add(p.toLowerCase(Locale.ROOT))) {
                        suggestions.save(new TagSuggestion(fileId, userId, p));
                        n++;
                    }
                }
                analyses.findByFileNodeIdAndUserId(fileId, userId).ifPresentOrElse(
                        a -> a.renew(config.model()),
                        () -> analyses.save(new AiAnalysis(fileId, userId, config.model())));
                return n;
            });
            return added == null ? 0 : added;
        }

        private RunResult result(@Nullable String abort) {
            return new RunResult(asked, withSuggestions, count, unreadable, failed, abort);
        }
    }

    // ── Vorschläge prüfen ────────────────────────────────────────

    @Transactional(readOnly = true)
    public long countOpen(String userId) {
        return suggestions.countByUserIdAndStatus(userId, Status.OPEN);
    }

    /** Offene Vorschläge nach Tag-Pfad, die häufigsten zuerst. */
    @Transactional(readOnly = true)
    public List<PathCount> openByPath(String userId) {
        Set<String> existing = tagRepository.findAllForUser(userId).stream()
                .map(t -> t.getFullPath().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        return suggestions.countByPath(userId, Status.OPEN).stream()
                .map(r -> new PathCount((String) r[0], (Long) r[1], existing.contains(((String) r[0]).toLowerCase(Locale.ROOT))))
                .toList();
    }

    /** Bilder mit einem offenen Vorschlag; Vorschläge zu Dateien, die es nicht mehr gibt, werden entfernt. */
    @Transactional
    public List<ImageFile> filesFor(String userId, String path) {
        List<Long> ids = suggestions.findFileIds(userId, Status.OPEN, path);
        Map<Long, ImageFile> byId = images.findAllById(ids).stream()
                .collect(Collectors.toMap(ImageFile::getId, i -> i));
        List<Long> gone = ids.stream().filter(id -> !byId.containsKey(id)).toList();
        if (!gone.isEmpty()) suggestions.deleteForFiles(gone);
        return byId.values().stream()
                .sorted(java.util.Comparator.comparing(ImageFile::getAddress))
                .toList();
    }

    /** Offene Vorschläge (Pfade) zu einer Datei. */
    @Transactional(readOnly = true)
    public List<String> openFor(Long fileId, String userId) {
        return suggestions.findByFileNodeIdAndUserIdAndStatus(fileId, userId, Status.OPEN).stream()
                .map(TagSuggestion::getPath)
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();
    }

    /**
     * Übernimmt einen Vorschlag für die Dateien: Tag anlegen, falls es ihn noch nicht gibt
     * (fehlende Ebenen mit), vergeben und die Vorschläge löschen.
     * @return wie viele Dateien den Tag neu bekommen haben
     */
    @Transactional
    public int accept(String userId, String path, Collection<Long> fileIds, boolean isPublic) {
        if (fileIds.isEmpty()) return 0;
        Tag tag = ensureTag(path, userId, isPublic);
        int added = tagService.addTagToAll(fileNodes.findAllById(fileIds), tag);
        suggestions.deleteFor(userId, path, fileIds);
        return added;
    }

    /** Verwirft einen Vorschlag für die Dateien; ein neuer Lauf schlägt ihn dort nicht wieder vor. */
    @Transactional
    public int reject(String userId, String path, Collection<Long> fileIds) {
        if (fileIds.isEmpty()) return 0;
        return suggestions.setStatus(userId, path, fileIds, Status.REJECTED);
    }

    /** Sichtbaren Tag zum Pfad finden (ohne Groß/klein) oder die fehlenden Ebenen als eigene Tags anlegen. */
    Tag ensureTag(String path, String userId, boolean isPublic) {
        List<Tag> visible = tagRepository.findAllForUser(userId);
        Tag parent = null;
        StringBuilder prefix = new StringBuilder();
        for (String part : path.split("/")) {
            if (part.isBlank()) continue;
            if (!prefix.isEmpty()) prefix.append('/');
            prefix.append(part.strip());
            String wanted = prefix.toString();
            Tag existing = visible.stream()
                    .filter(t -> t.getFullPath().equalsIgnoreCase(wanted))
                    // eigene vor öffentlichen fremden
                    .min(java.util.Comparator.comparing((Tag t) -> !userId.equals(t.getOwnerUserId())))
                    .orElse(null);
            parent = existing != null ? existing : tagService.createTag(part.strip(), parent, userId, isPublic);
        }
        if (parent == null) throw new IllegalArgumentException("Leerer Tag-Pfad");
        return parent;
    }
}
