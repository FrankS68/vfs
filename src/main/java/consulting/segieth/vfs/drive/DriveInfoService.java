package consulting.segieth.vfs.drive;

import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import consulting.segieth.vfs.ai.AiLock;
import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.FileNodeRepository;
import consulting.segieth.vfs.domain.FileSystem;
import consulting.segieth.vfs.domain.FileSystemRepository;
import consulting.segieth.vfs.drive.DriveInfoChanges.Full;
import consulting.segieth.vfs.drive.DriveInfoChanges.Lock;
import consulting.segieth.vfs.drive.DriveInfoChanges.NodePart;
import consulting.segieth.vfs.drive.DriveInfoChanges.Scanned;
import consulting.segieth.vfs.drive.DriveInfoFile.Entry;
import consulting.segieth.vfs.drive.DriveInfoFile.Journal;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

/**
 * Gleicht die Infos eines Laufwerks über die Dateien in {@code .vfs} mit den anderen
 * Rechnern ab, auf denen VFS dasselbe Laufwerk kennt (siehe {@link DriveInfoFile}):
 * <ol>
 * <li>Kennt ein anderer Rechner das Laufwerk neu, schreibt dieser Rechner einmal seinen
 *     vollständigen Stand zum Zusammenführen.</li>
 * <li>Neue Änderungen der anderen kommen in die DB. Wer zuletzt geändert hat, gewinnt.</li>
 * <li>Eigene Änderungen kommen in die eigene Datei.</li>
 * <li>Was alle gelesen haben, fliegt wieder raus.</li>
 * </ol>
 * Läuft alle paar Sekunden im Hintergrund, nur für Laufwerke mit eingeschaltetem Abgleich.
 */
@Service
public class DriveInfoService {

    private static final Logger log = LoggerFactory.getLogger(DriveInfoService.class);

    private static final String SELF = "rechner-id";
    private static final Duration ACTIVE_REFRESH = Duration.ofHours(1);

    private final FileSystemRepository systems;
    private final FileNodeRepository nodes;
    private final DriveInfoStampRepository stamps;
    private final DriveInfoParkedRepository parked;
    private final DriveInfoSettingRepository settings;
    private final DriveInfoParts parts;
    private final DriveInfoChanges changes;
    private final TransactionTemplate tx;
    private final Duration tick;
    private final Duration check;

    private final Map<String, Drive> drives = new HashMap<>();
    private @Nullable ScheduledExecutorService executor;
    private @Nullable String selfId;

    /** Was dieser Rechner zu einem Laufwerk im Speicher hält. */
    private static final class Drive {
        @Nullable Journal me;
        final Map<String, Journal> peers = new HashMap<>();
        final Map<String, FileTime> peerTimes = new HashMap<>();
        final List<Lock> locks = new ArrayList<>();
        final Set<String> scanned = new HashSet<>();
        boolean full;
        LocalDateTime checked = LocalDateTime.MIN;
    }

    DriveInfoService(FileSystemRepository systems, FileNodeRepository nodes, DriveInfoStampRepository stamps,
            DriveInfoParkedRepository parked, DriveInfoSettingRepository settings, DriveInfoParts parts,
            DriveInfoChanges changes, PlatformTransactionManager transactionManager,
            @Value("${vfs.laufwerksinfos.takt:5s}") Duration tick,
            @Value("${vfs.laufwerksinfos.pruefen:30s}") Duration check) {
        this.systems = systems;
        this.nodes = nodes;
        this.stamps = stamps;
        this.parked = parked;
        this.settings = settings;
        this.parts = parts;
        this.changes = changes;
        this.tx = new TransactionTemplate(transactionManager);
        this.tick = tick;
        this.check = check;
    }

    @PostConstruct
    void start() {
        if (tick.isZero() || tick.isNegative()) return;
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "vfs-laufwerksinfos");
            t.setDaemon(true);
            return t;
        });
        executor.scheduleWithFixedDelay(() -> {
            try {
                sync();
            } catch (RuntimeException e) {
                log.warn("Abgleich der Laufwerksinfos fehlgeschlagen", e);
            }
        }, tick.toMillis(), tick.toMillis(), TimeUnit.MILLISECONDS);
    }

    @PreDestroy
    void stop() {
        if (executor != null) executor.shutdownNow();
    }

    /** Ist der Abgleich für dieses Laufwerk eingeschaltet? */
    public boolean isShared(String system) {
        return shared().containsKey(system);
    }

    /** Liegen auf dem Laufwerk schon Dateien anderer Rechner? Dann gleich mit abgleichen. */
    public static boolean hasDriveInfo(Path root) {
        return Files.isDirectory(DriveInfoFile.dir(root));
    }

    /** Regelmäßiger Abgleich: eigene Änderungen schreiben, ab und zu nach fremden sehen. */
    public void sync() {
        sync(false);
    }

    /** Sofort alles abgleichen, auch fremde Änderungen. */
    public void syncNow() {
        sync(true);
    }

    private synchronized void sync(boolean force) {
        Map<String, FileSystem> shared = shared();
        collect(shared);
        Set<String> due = new HashSet<>(tx.execute(s -> stamps.systemsWithUnpublished()));
        LocalDateTime now = LocalDateTime.now();
        for (FileSystem fs : shared.values()) {
            Drive drive = drive(fs.getName());
            boolean checkDue = force || drive.checked.isBefore(now.minus(check));
            if (!checkDue && !due.contains(fs.getName()) && drive.locks.isEmpty() && drive.scanned.isEmpty() && !drive.full) {
                continue;
            }
            Path root = Paths.get(fs.getAddress());
            if (!Files.isDirectory(root)) continue; // Laufwerk gerade nicht da: später
            try {
                sync(fs, root, drive, now);
                drive.checked = now;
            } catch (IOException | RuntimeException e) {
                log.warn("Abgleich der Laufwerksinfos für {} fehlgeschlagen: {}", fs.getAddress(), e.toString());
            }
        }
    }

    private Map<String, FileSystem> shared() {
        Map<String, FileSystem> result = new LinkedHashMap<>();
        tx.execute(s -> {
            for (FileSystem fs : systems.findAllByType("system")) {
                if (fs.isDriveInfo()) result.put(fs.getName(), fs);
            }
            return null;
        });
        return result;
    }

    private synchronized Drive drive(String system) {
        return drives.computeIfAbsent(system, s -> new Drive());
    }

    /** Was seit dem letzten Mal geändert wurde: Zeitpunkte merken, Rest pro Laufwerk vormerken. */
    private void collect(Map<String, FileSystem> shared) {
        List<Object> batch = changes.drain();
        if (batch.isEmpty()) return;
        LocalDateTime now = LocalDateTime.now();
        tx.executeWithoutResult(s -> {
            for (Object change : batch) {
                switch (change) {
                    case NodePart np -> nodes.findById(np.nodeId())
                            .filter(n -> shared.containsKey(n.getSystem()))
                            .ifPresent(n -> touch(n.getId(), np.part(), now));
                    case Lock l when shared.containsKey(l.system()) -> {
                        FileNode node = node(l.system(), l.address());
                        if (node != null) touch(node.getId(), DriveInfoFile.LOCK, now);
                        else drive(l.system()).locks.add(l);
                    }
                    case Scanned sc when shared.containsKey(sc.system()) -> drive(sc.system()).scanned.add(sc.address());
                    case Full f when shared.containsKey(f.system()) -> drive(f.system()).full = true;
                    default -> { }
                }
            }
        });
    }

    /** Ein Teil hat sich hier geändert ({@code part == null}: alle Teile neu schreiben). */
    private void touch(Long nodeId, @Nullable String part, LocalDateTime now) {
        if (part == null) {
            for (DriveInfoStamp st : stamps.findByFileNodeId(nodeId)) st.setPublished(false);
            return;
        }
        DriveInfoStamp st = stamps.findByFileNodeIdAndPart(nodeId, part)
                .orElseGet(() -> stamps.save(new DriveInfoStamp(nodeId, part, now)));
        st.setChangedAt(now);
        st.setPublished(false);
    }

    private void sync(FileSystem fs, Path root, Drive drive, LocalDateTime now) throws IOException {
        String system = fs.getName();
        Journal me = drive.me != null ? drive.me : load(root, system);
        Journal before = me.copy();
        readPeers(root, me.id(), drive);
        List<Journal> peers = new ArrayList<>(drive.peers.values());

        // 1. vollständiger Stand für Rechner, die das Laufwerk neu kennen (vor dem Übernehmen!)
        List<Journal> needFull = peers.stream()
                .filter(p -> DriveSync.active(p, now) && DriveSync.needsFull(me, p)).toList();
        if (!needFull.isEmpty() || drive.full) {
            long start = me.next();
            int written = writeFull(fs, root, me, now);
            for (Journal p : needFull) me.full().put(p.id(), start);
            log.info("Laufwerksinfos {}: vollständiger Stand für {} ({} Einträge)", fs.getAddress(),
                    needFull.isEmpty() ? "alle" : needFull.stream().map(Journal::name).toList(), written);
            drive.full = false;
        }

        // 2. Änderungen der anderen übernehmen
        for (Journal peer : peers) {
            OptionalLong from = DriveSync.readFrom(me, peer);
            if (from.isEmpty()) continue;
            var todo = peer.entries().tailMap(from.getAsLong(), true);
            long last = from.getAsLong() - 1;
            if (!todo.isEmpty()) {
                int applied = importEntries(fs, root, todo.values(), now);
                last = todo.lastKey();
                log.info("Laufwerksinfos {}: {} Änderungen von {} übernommen", fs.getAddress(), applied, peer.name());
            }
            Long read = me.read().get(peer.id());
            if (read == null || last > read) me.read().put(peer.id(), last);
        }
        me.read().keySet().retainAll(drive.peers.keySet());

        // 3. vorgemerkte Änderungen anderer zu Dateien, die eben eingelesen wurden
        if (!drive.scanned.isEmpty()) {
            Set<String> folders = new HashSet<>(drive.scanned);
            drive.scanned.clear();
            for (String folder : folders) applyParked(fs, root, folder);
        }

        // 4. eigene Änderungen schreiben
        publish(fs, root, me, drive, now);

        // 5. Gelesenes löschen, Datei schreiben, wenn sich etwas geändert hat
        DriveSync.prune(me, peers, now);
        me.name = hostName();
        boolean changed = !me.sameAs(before) || !Files.exists(DriveInfoFile.file(root, me.id()));
        if (changed || me.active() == null || me.active().isBefore(now.minus(ACTIVE_REFRESH))) {
            me.active = now;
            DriveInfoFile.write(root, me);
            saveSetting("seq." + system, Long.toString(me.next() - 1));
        }
        drive.me = me;
    }

    private Journal load(Path root, String system) throws IOException {
        String id = selfId();
        Path file = DriveInfoFile.file(root, id);
        if (Files.exists(file)) return DriveInfoFile.read(file, id);
        Journal fresh = new Journal(id);
        // Datei verschwunden: bei der letzten Nummer weitermachen, die anderen holen sich den
        // vollständigen Stand, weil sie Gelöschtes nicht mehr lesen können
        fresh.deletedUpTo = setting("seq." + system).map(Long::parseLong).orElse(0L);
        return fresh;
    }

    private void readPeers(Path root, String selfId, Drive drive) throws IOException {
        Set<String> present = new HashSet<>();
        Path dir = DriveInfoFile.dir(root);
        if (Files.isDirectory(dir)) {
            try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*" + DriveInfoFile.SUFFIX)) {
                for (Path file : files) {
                    String name = file.getFileName().toString();
                    String id = name.substring(0, name.length() - DriveInfoFile.SUFFIX.length());
                    if (id.equals(selfId)) continue;
                    present.add(id);
                    try {
                        FileTime time = Files.getLastModifiedTime(file);
                        if (!time.equals(drive.peerTimes.get(id))) {
                            drive.peers.put(id, DriveInfoFile.read(file, id));
                            drive.peerTimes.put(id, time);
                        }
                    } catch (NoSuchFileException e) {
                        present.remove(id);
                    }
                }
            }
        }
        drive.peers.keySet().retainAll(present);
        drive.peerTimes.keySet().retainAll(present);
    }

    /** Alles, was dieser Rechner zu dem Laufwerk weiß, als Einträge zum Zusammenführen. */
    private int writeFull(FileSystem fs, Path root, Journal me, LocalDateTime now) {
        int[] count = {0};
        tx.executeWithoutResult(s -> {
            Map<Long, Set<String>> withData = parts.partsWithData(fs.getName());
            for (var e : withData.entrySet()) {
                FileNode node = nodes.findById(e.getKey()).orElse(null);
                String rel = node == null ? null : DriveInfoFile.rel(root, Paths.get(node.getAddress()));
                if (rel == null) continue;
                Map<String, DriveInfoStamp> byPart = new HashMap<>();
                stamps.findByFileNodeId(node.getId()).forEach(st -> byPart.put(st.getPart(), st));
                for (String part : e.getValue()) {
                    DriveInfoStamp st = byPart.get(part);
                    me.append(new Entry(rel, part, true, st != null ? st.getChangedAt() : now, parts.read(node, part)));
                    count[0]++;
                }
            }
            for (AiLock lock : parts.locks(fs.getName())) {
                String rel = DriveInfoFile.rel(root, Paths.get(lock.getAddress()));
                if (rel == null) continue;
                me.append(new Entry(rel, DriveInfoFile.LOCK, true, lock.getLockedAt(), List.of(lock.getLockedBy())));
                count[0]++;
            }
        });
        return count[0];
    }

    /** Eigene Änderungen, die noch nicht in der Datei stehen. */
    private void publish(FileSystem fs, Path root, Journal me, Drive drive, LocalDateTime now) {
        tx.executeWithoutResult(s -> {
            for (DriveInfoStamp st : stamps.findUnpublished(fs.getName())) {
                FileNode node = nodes.findById(st.getFileNodeId()).orElse(null);
                String rel = node == null ? null : DriveInfoFile.rel(root, Paths.get(node.getAddress()));
                if (rel != null) {
                    me.append(new Entry(rel, st.getPart(), false, st.getChangedAt(), parts.read(node, st.getPart())));
                }
                st.setPublished(true);
            }
            for (Lock l : drive.locks) {
                String rel = DriveInfoFile.rel(root, Paths.get(l.address()));
                if (rel != null) {
                    me.append(new Entry(rel, DriveInfoFile.LOCK, false, now, parts.readLock(l.system(), l.address())));
                }
            }
            drive.locks.clear();
        });
    }

    /** Übernimmt Einträge eines anderen Rechners; Dateien, die es hier noch nicht gibt, vormerken. */
    private int importEntries(FileSystem fs, Path root, Iterable<String> encoded, LocalDateTime now) {
        int[] applied = {0};
        DriveInfoChanges.suppressed(() -> tx.execute(s -> {
            for (String text : encoded) {
                Entry entry = DriveInfoFile.decode(text);
                if (entry == null) continue;
                if (apply(fs, root, entry, text, now)) applied[0]++;
            }
            return null;
        }));
        return applied[0];
    }

    private boolean apply(FileSystem fs, Path root, Entry entry, String text, LocalDateTime now) {
        String system = fs.getName();
        String address = DriveInfoFile.resolve(root, entry.rel()).toString();
        FileNode node = node(system, address);
        if (node == null) {
            if (entry.part().equals(DriveInfoFile.LOCK)) {
                parts.applyLock(system, address, entry.merge(), entry.changed(), entry.data());
                return true;
            }
            park(system, entry, text);
            return false;
        }
        DriveInfoStamp st = stamps.findByFileNodeIdAndPart(node.getId(), entry.part()).orElse(null);
        if (!entry.merge()) {
            if (st != null && !st.getChangedAt().isBefore(entry.changed())) return false; // hier neuer
            parts.apply(node, entry.part(), false, entry.changed(), entry.data());
            stamp(st, node.getId(), entry.part(), entry.changed(), true);
            return true;
        }
        boolean more = parts.apply(node, entry.part(), true, entry.changed(), entry.data());
        if (more) {
            // hier ist mehr da: den zusammengeführten Stand an die anderen schicken
            stamp(st, node.getId(), entry.part(), now, false);
        } else if (st == null) {
            stamp(null, node.getId(), entry.part(), entry.changed(), true);
        }
        return true;
    }

    private void stamp(@Nullable DriveInfoStamp st, Long nodeId, String part, LocalDateTime changed, boolean published) {
        if (st == null) {
            st = stamps.save(new DriveInfoStamp(nodeId, part, changed));
        }
        st.setChangedAt(changed);
        st.setPublished(published);
    }

    private void park(String system, Entry entry, String text) {
        Optional<DriveInfoParked> existing = parked.findFirstBySystemAndRelAndPart(system, entry.rel(), entry.part());
        if (existing.isEmpty()) {
            parked.save(new DriveInfoParked(system, entry.rel(), entry.part(), entry.changed(), text));
        } else if (!existing.get().getChanged().isAfter(entry.changed())) {
            existing.get().replace(entry.changed(), text);
        }
    }

    private void applyParked(FileSystem fs, Path root, String folderAddress) {
        String folder = DriveInfoFile.rel(root, Paths.get(folderAddress));
        if (folder == null) return;
        LocalDateTime now = LocalDateTime.now();
        DriveInfoChanges.suppressed(() -> tx.execute(s -> {
            for (DriveInfoParked p : parked.findBySystemAndFolder(fs.getName(), folder)) {
                Entry entry = DriveInfoFile.decode(p.getEntry());
                String address = DriveInfoFile.resolve(root, p.getRel()).toString();
                if (entry != null && node(fs.getName(), address) != null) {
                    apply(fs, root, entry, p.getEntry(), now);
                    parked.delete(p);
                }
            }
            return null;
        }));
    }

    private @Nullable FileNode node(String system, String address) {
        FileNode node = nodes.findBySystemAndAddress(system, address);
        return node != null ? node : nodes.findFirstBySystemAndAddressIgnoreCase(system, address);
    }

    // ── Einstellungen dieses Rechners ────────────────────────────

    synchronized String selfId() {
        if (selfId == null) {
            selfId = setting(SELF).orElseGet(() -> {
                String id = UUID.randomUUID().toString().substring(0, 8);
                saveSetting(SELF, id);
                return id;
            });
        }
        return selfId;
    }

    private Optional<String> setting(String name) {
        return tx.execute(s -> settings.findById(name).map(DriveInfoSetting::getValue));
    }

    private void saveSetting(String name, String value) {
        tx.executeWithoutResult(s -> settings.findById(name).ifPresentOrElse(
                st -> st.setValue(value),
                () -> settings.save(new DriveInfoSetting(name, value))));
    }

    static String hostName() {
        String env = System.getenv("COMPUTERNAME");
        if (env != null && !env.isBlank()) return env;
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (IOException e) {
            return "VFS";
        }
    }
}
