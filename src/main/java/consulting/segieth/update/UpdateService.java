package consulting.segieth.update;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import consulting.segieth.DesktopLauncher;
import consulting.segieth.changelog.Changelog;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Updates für VFS.exe / VFS-java.cmd aus den GitHub-Releases.
 * <ul>
 * <li><b>Kanal Release:</b> das neueste Release ({@code releases/latest}), entsteht
 * durch einen Tag {@code vX.Y.Z}.</li>
 * <li><b>Kanal Snapshot:</b> zusätzlich das Vorab-Release {@code snapshot}, das bei
 * jedem Merge auf {@code main} neu gebaut wird.</li>
 * </ul>
 * Neuer ist, was eine höhere Build-Nummer hat (Laufnummer des Workflows); ein
 * lokal gebautes VFS hat Build 0. Geladen wird das Paket der eigenen Variante,
 * mit SHA-256 geprüft und nach {@code %USERPROFILE%/.vfs/updates/staging}
 * ausgepackt. Eingespielt wird es erst beim Neustart durch {@link UpdateScript}.
 * <p>
 * Abgefragt werden nur die Download-Adressen von github.com, nicht die
 * GitHub-API: kein Token, keine Begrenzung auf 60 Abfragen pro Stunde.
 */
@Service
@Profile("desktop")
public class UpdateService {

    private static final Logger log = LoggerFactory.getLogger(UpdateService.class);

    static final String METADATA = "vfs-update.json";
    static final String SNAPSHOT_TAG = "snapshot";

    public enum Channel {
        RELEASE("Release"), SNAPSHOT("Snapshot");

        private final String label;

        Channel(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** Paketvariante, abhängig davon, wie VFS installiert ist. */
    enum Variant {
        /** mit eigener Java-Laufzeit, Starter VFS.exe */
        WINDOWS("windows"),
        /** ohne Laufzeit, Starter VFS-java.cmd */
        WINDOWS_OHNE_JAVA("windows-ohne-java");

        final String key;

        Variant(String key) {
            this.key = key;
        }
    }

    public enum State {
        /** noch nicht geprüft */
        UNBEKANNT,
        AKTUELL,
        VERFUEGBAR,
        WIRD_GELADEN,
        /** geladen und ausgepackt, wird beim Neustart eingespielt */
        BEREIT,
        FEHLER
    }

    /** @param offer das angebotene Update (bei VERFUEGBAR, WIRD_GELADEN, BEREIT) */
    public record Status(State state, UpdateInfo offer, String message) {
    }

    /** Laufende Version aus META-INF/build-info.properties. */
    public record Installed(String version, long build, String channel, String commit) {
        public String label() {
            if (build <= 0) {
                return version + " (lokal gebaut)";
            }
            return "snapshot".equals(channel) ? "Snapshot #" + build : version + " (#" + build + ")";
        }
    }

    private final Installed installed;
    private final Optional<Path> launcher;
    private final boolean windows;
    private final Path home;
    private final String baseUrl;
    private final HttpClient http;
    private final JsonMapper json = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    private ApplicationContext context;
    private Status status = new Status(State.UNBEKANNT, null, null);
    private Path staged;

    @Autowired
    public UpdateService(ObjectProvider<BuildProperties> buildProperties,
            @Value("${vfs.update.base-url:https://github.com/FrankS68/vfs/releases}") String baseUrl,
            ApplicationContext context) {
        this(installed(buildProperties.getIfAvailable()),
                DesktopLauncher.currentLauncher().map(Paths::get),
                System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win"),
                Paths.get(System.getProperty("user.home"), ".vfs"),
                baseUrl,
                HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .connectTimeout(Duration.ofSeconds(15))
                        .build());
        this.context = context;
    }

    UpdateService(Installed installed, Optional<Path> launcher, boolean windows, Path home, String baseUrl,
            HttpClient http) {
        this.installed = installed;
        this.launcher = launcher;
        this.windows = windows;
        this.home = home;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.http = http;
    }

    public static Installed installed(BuildProperties build) {
        if (build == null) {
            return new Installed("unbekannt", 0, "local", "unbekannt");
        }
        long number;
        try {
            number = Long.parseLong(build.get("vfsBuild"));
        } catch (RuntimeException e) {
            number = 0;
        }
        String version = Optional.ofNullable(build.get("vfsVersion")).orElse(build.getVersion());
        return new Installed(version, number,
                Optional.ofNullable(build.get("vfsChannel")).orElse("local"),
                Optional.ofNullable(build.get("vfsCommit")).orElse("unbekannt"));
    }

    /** Nur unter Windows und wenn VFS über VFS.exe oder VFS-java.cmd läuft. */
    public boolean isAvailable() {
        return windows && launcher.isPresent() && installDir().isPresent();
    }

    public Installed installed() {
        return installed;
    }

    public synchronized Status status() {
        return status;
    }

    // ── Kanal ──────────────────────────────────────────────────────────

    public Channel channel() {
        Properties props = new Properties();
        Path file = settingsFile();
        if (Files.exists(file)) {
            try (InputStream in = Files.newInputStream(file)) {
                props.load(in);
            } catch (IOException e) {
                log.warn("{} nicht lesbar: {}", file, e.getMessage());
            }
        }
        return "snapshot".equalsIgnoreCase(props.getProperty("channel")) ? Channel.SNAPSHOT : Channel.RELEASE;
    }

    public void setChannel(Channel channel) throws IOException {
        Properties props = new Properties();
        props.setProperty("channel", channel.name().toLowerCase(Locale.ROOT));
        Files.createDirectories(home);
        try (OutputStream out = Files.newOutputStream(settingsFile())) {
            props.store(out, "VFS-Updates: release oder snapshot");
        }
        synchronized (this) {
            if (status.state() != State.WIRD_GELADEN) {
                status = new Status(State.UNBEKANNT, null, null);
            }
        }
    }

    private Path settingsFile() {
        return home.resolve("update.properties");
    }

    // ── Prüfen ─────────────────────────────────────────────────────────

    @EventListener(ApplicationReadyEvent.class)
    public void checkAfterStart() {
        if (!isAvailable()) {
            return;
        }
        Thread thread = new Thread(this::check, "vfs-update-check");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Fragt GitHub nach einem neueren Paket im gewählten Kanal. Ist schon eines geladen
     * (BEREIT), wird es nur durch ein noch neueres abgelöst; sonst bleibt es dabei.
     */
    public Status check() {
        synchronized (this) {
            if (status.state() == State.WIRD_GELADEN) {
                return status;
            }
        }
        Status result;
        try {
            List<UpdateInfo> candidates = new ArrayList<>();
            fetch(baseUrl + "/latest/download/" + METADATA).ifPresent(candidates::add);
            if (channel() == Channel.SNAPSHOT) {
                fetch(baseUrl + "/download/" + SNAPSHOT_TAG + "/" + METADATA).ifPresent(candidates::add);
            }
            result = newest(installed, candidates)
                    .map(offer -> new Status(State.VERFUEGBAR, offer, "Update " + offer.label() + " verfügbar"))
                    .orElseGet(() -> new Status(State.AKTUELL, null,
                            candidates.isEmpty() ? "noch kein Paket veröffentlicht" : "aktuell"));
        } catch (IOException | RuntimeException e) {
            log.warn("Update-Prüfung fehlgeschlagen: {}", e.toString());
            result = new Status(State.FEHLER, null, "Prüfung fehlgeschlagen: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            result = new Status(State.FEHLER, null, "unterbrochen");
        }
        synchronized (this) {
            if (status.state() == State.BEREIT) {
                status = newerThanStaged(status, result);
            } else if (status.state() != State.WIRD_GELADEN) {
                status = result;
            }
            return status;
        }
    }

    /**
     * Schon ein Update geladen, aber noch nicht neu gestartet: ein neueres Angebot löst es ab
     * (der nächste Download ersetzt das geladene), sonst bleibt es beim geladenen.
     */
    static Status newerThanStaged(Status ready, Status checked) {
        UpdateInfo offer = checked.offer();
        if (checked.state() == State.VERFUEGBAR && offer != null && offer.build() > ready.offer().build()) {
            return new Status(State.VERFUEGBAR, offer,
                    "Update " + offer.label() + " verfügbar (geladen ist " + ready.offer().label() + ")");
        }
        return ready;
    }

    /** Das neueste Angebot mit höherer Build-Nummer als die laufende Version. */
    static Optional<UpdateInfo> newest(Installed installed, List<UpdateInfo> candidates) {
        return candidates.stream()
                .filter(c -> c.build() > installed.build())
                .max(Comparator.comparingLong(UpdateInfo::build));
    }

    private Optional<UpdateInfo> fetch(String url) throws IOException, InterruptedException {
        HttpResponse<String> response = http.send(request(url), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 404) {
            return Optional.empty(); // Kanal noch ohne Paket
        }
        if (response.statusCode() != 200) {
            throw new IOException("HTTP " + response.statusCode() + " für " + url);
        }
        return Optional.of(json.readValue(response.body(), UpdateInfo.class).validated());
    }

    /**
     * Die Änderungsliste ({@code CHANGELOG.md}) am Release des angebotenen Updates,
     * damit die Seite „Änderungen“ vor dem Laden zeigt, was es bringt.
     *
     * @return leer, wenn das Release keine hat oder GitHub nicht erreichbar ist
     */
    public Optional<String> changelogFor(UpdateInfo offer) {
        String url = baseUrl + "/download/" + offer.tag() + "/" + Changelog.FILE;
        try {
            HttpResponse<String> response = http.send(
                    HttpRequest.newBuilder(URI.create(url))
                            .timeout(Duration.ofSeconds(30))
                            .header("User-Agent", "VFS-Updater")
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return response.statusCode() == 200 ? Optional.of(response.body()) : Optional.empty();
        } catch (IOException | RuntimeException e) {
            log.info("Änderungsliste für {} nicht geladen: {}", offer.label(), e.toString());
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    private static HttpRequest request(String url) {
        return HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMinutes(10))
                .header("User-Agent", "VFS-Updater")
                .GET().build();
    }

    // ── Laden ──────────────────────────────────────────────────────────

    /**
     * Lädt das angebotene Paket, prüft die Prüfsumme und packt es nach
     * {@code updates/staging} aus. Danach Zustand BEREIT.
     */
    public Status download() {
        UpdateInfo offer;
        synchronized (this) {
            if (status.state() != State.VERFUEGBAR) {
                return status;
            }
            offer = status.offer();
            status = new Status(State.WIRD_GELADEN, offer, "Update " + offer.label() + " wird geladen");
        }
        Status result;
        try {
            Path folder = fetchAndUnpack(offer);
            synchronized (this) {
                staged = folder;
            }
            result = new Status(State.BEREIT, offer, "Update " + offer.label() + " wird beim Neustart eingespielt");
        } catch (IOException | RuntimeException e) {
            log.warn("Update konnte nicht geladen werden", e);
            result = new Status(State.FEHLER, null, "Laden fehlgeschlagen: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            result = new Status(State.FEHLER, null, "unterbrochen");
        }
        synchronized (this) {
            status = result;
            return status;
        }
    }

    Path fetchAndUnpack(UpdateInfo offer) throws IOException, InterruptedException {
        Variant variant = variant();
        UpdateInfo.Asset asset = offer.assets().get(variant.key);
        if (asset == null) {
            throw new IOException("Paket " + variant.key + " fehlt in " + offer.label());
        }
        Path updates = home.resolve("updates");
        Files.createDirectories(updates);
        deleteOldDownloads(updates);

        Path part = updates.resolve(asset.name() + ".part");
        String url = baseUrl + "/download/" + offer.tag() + "/" + asset.name();
        log.info("Lade Update {} von {}", offer.label(), url);
        HttpResponse<InputStream> response = http.send(request(url), HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            response.body().close();
            throw new IOException("HTTP " + response.statusCode() + " für " + url);
        }
        String sha256 = copyWithSha256(response.body(), part);
        if (!sha256.equalsIgnoreCase(asset.sha256())) {
            Files.deleteIfExists(part);
            throw new IOException("Prüfsumme stimmt nicht, Download verworfen");
        }
        Path zip = updates.resolve(asset.name());
        Files.move(part, zip, StandardCopyOption.REPLACE_EXISTING);

        Path staging = updates.resolve("staging");
        deleteRecursively(staging);
        unzip(zip, staging);
        Path folder = staging.resolve("VFS");
        String launcherName = launcher.orElseThrow().getFileName().toString();
        if (!Files.isDirectory(folder.resolve("app")) || !Files.exists(folder.resolve(launcherName))) {
            throw new IOException("Paket unvollständig: " + launcherName + " oder app\\ fehlt");
        }
        return folder;
    }

    /** Variante der Installation: mit VFS.exe im Ordner das Paket mit Laufzeit. */
    Variant variant() {
        Path dir = installDir().orElseThrow();
        return Files.exists(dir.resolve("VFS.exe")) ? Variant.WINDOWS : Variant.WINDOWS_OHNE_JAVA;
    }

    /** Ordner der Installation: der des Starters, sofern er {@code app\} enthält. */
    Optional<Path> installDir() {
        return launcher.map(Path::toAbsolutePath).map(Path::getParent)
                .filter(dir -> Files.isDirectory(dir.resolve("app")));
    }

    static String copyWithSha256(InputStream in, Path target) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        try (InputStream source = new DigestInputStream(in, digest)) {
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /** Packt aus; Einträge, die aus dem Zielordner hinauszeigen ({@code ../}), werden abgelehnt. */
    static void unzip(Path zip, Path target) throws IOException {
        Path root = target.toAbsolutePath().normalize();
        Files.createDirectories(root);
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                Path path = root.resolve(entry.getName()).normalize();
                if (!path.startsWith(root)) {
                    throw new IOException("ungültiger Eintrag im Paket: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(path);
                } else {
                    Files.createDirectories(path.getParent());
                    Files.copy(in, path, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static void deleteOldDownloads(Path updates) throws IOException {
        try (DirectoryStream<Path> old = Files.newDirectoryStream(updates, "*.{zip,part}")) {
            for (Path file : old) {
                Files.deleteIfExists(file);
            }
        }
    }

    static void deleteRecursively(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(dir)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }
    }

    // ── Neustart ───────────────────────────────────────────────────────

    /**
     * Startet {@link UpdateScript} und beendet VFS. Das Skript wartet auf das
     * Ende, kopiert das neue Paket über die Installation und startet VFS neu.
     */
    public void restart() throws IOException {
        Path folder;
        synchronized (this) {
            if (status.state() != State.BEREIT || staged == null) {
                throw new IOException("kein Update bereit");
            }
            folder = staged;
        }
        Path install = installDir().orElseThrow(() -> new IOException("Installationsordner nicht gefunden"));
        Path updates = home.resolve("updates");
        Path script = updates.resolve("update.cmd");
        Files.writeString(script, UpdateScript.create(ProcessHandle.current().pid(), folder, install,
                launcher.orElseThrow()), StandardCharsets.UTF_8);
        Path logFile = updates.resolve("update.log");
        Process updater = new ProcessBuilder("cmd.exe", "/c", script.toString())
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(logFile.toFile()))
                .start();
        updater.getOutputStream().close(); // keine Eingabe
        log.info("Update wird eingespielt, VFS beendet sich (Protokoll: {})", logFile);

        // kurz warten, damit die Antwort an den Browser noch rausgeht
        Thread exit = new Thread(() -> {
            try {
                Thread.sleep(1500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            int code = context != null ? SpringApplication.exit(context, () -> 0) : 0;
            System.exit(code);
        }, "vfs-update-exit");
        exit.start();
    }
}
