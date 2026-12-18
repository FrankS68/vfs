package consulting.segieth.update;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.info.BuildProperties;

import com.sun.net.httpserver.HttpServer;

import consulting.segieth.update.UpdateService.Channel;
import consulting.segieth.update.UpdateService.Installed;
import consulting.segieth.update.UpdateService.State;
import consulting.segieth.update.UpdateService.Status;

/** Prüfen, Laden und Auspacken gegen einen lokalen Server, der GitHub-Releases spielt. */
class UpdateServiceTest {

    @TempDir
    Path tmp;

    private HttpServer server;
    private final Map<String, byte[]> files = new HashMap<>();
    private String baseUrl;
    private Path install;

    @BeforeEach
    void starteServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] body = files.get(exchange.getRequestURI().getPath());
            if (body == null) {
                exchange.sendResponseHeaders(404, -1);
            } else {
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            }
            exchange.close();
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/releases";

        install = Files.createDirectories(tmp.resolve("Tools").resolve("VFS"));
        Files.createDirectories(install.resolve("app"));
        Files.writeString(install.resolve("VFS.exe"), "alt");
    }

    @AfterEach
    void stoppeServer() {
        server.stop(0);
    }

    @Test
    void releaseKanalFindetLaedtUndPacktAus() throws Exception {
        veroeffentliche("v1.2.0", "1.2.0", 10, "release", "/releases/latest/download/");
        UpdateService service = service(5);

        Status status = service.check();
        assertEquals(State.VERFUEGBAR, status.state());
        assertEquals("1.2.0", status.offer().label());

        status = service.download();
        assertEquals(State.BEREIT, status.state(), status.message());
        Path staged = tmp.resolve("home/updates/staging/VFS");
        assertEquals("neu 1.2.0", Files.readString(staged.resolve("app/vfs.jar")));
        assertTrue(Files.exists(staged.resolve("VFS.exe")));
        // die Installation selbst bleibt bis zum Neustart unverändert
        assertEquals("alt", Files.readString(install.resolve("VFS.exe")));
    }

    @Test
    void snapshotKanalNimmtDenNeuestenBuild() throws Exception {
        veroeffentliche("v1.2.0", "1.2.0", 10, "release", "/releases/latest/download/");
        veroeffentliche("snapshot", "1.0.12", 12, "snapshot", "/releases/download/snapshot/");
        UpdateService service = service(5);

        assertEquals("1.2.0", service.check().offer().label(), "Release-Kanal sieht keine Snapshots");

        service.setChannel(Channel.SNAPSHOT);
        assertEquals(Channel.SNAPSHOT, service.channel());
        Status status = service.check();
        assertEquals("Snapshot #12", status.offer().label());
        assertEquals(State.BEREIT, service.download().state());
    }

    @Test
    void geladenesUpdateWirdVonNeueremAbgeloest() throws Exception {
        veroeffentliche("snapshot", "1.0.12", 12, "snapshot", "/releases/download/snapshot/");
        UpdateService service = service(5);
        service.setChannel(Channel.SNAPSHOT);
        service.check();
        assertEquals(State.BEREIT, service.download().state());

        assertEquals(State.BEREIT, service.check().state(), "nichts Neueres: es bleibt beim geladenen");

        // neuer Snapshot, während VFS noch nicht neu gestartet ist
        veroeffentliche("snapshot", "1.0.13", 13, "snapshot", "/releases/download/snapshot/");
        Status newer = service.check();
        assertEquals(State.VERFUEGBAR, newer.state());
        assertEquals("Snapshot #13", newer.offer().label());
        assertTrue(newer.message().contains("geladen ist Snapshot #12"), newer.message());

        assertEquals(State.BEREIT, service.download().state());
        assertEquals("neu 1.0.13", Files.readString(tmp.resolve("home/updates/staging/VFS/app/vfs.jar")));
    }

    @Test
    void fehlschlagBeimPruefenVergisstDasGeladeneNicht() {
        Status ready = new Status(State.BEREIT, info("1.0.12", 12, "snapshot"), "bereit");
        assertEquals(ready, UpdateService.newerThanStaged(ready, new Status(State.FEHLER, null, "offline")));
        assertEquals(ready, UpdateService.newerThanStaged(ready, new Status(State.AKTUELL, null, "aktuell")));
        assertEquals(ready, UpdateService.newerThanStaged(ready,
                new Status(State.VERFUEGBAR, info("1.0.12", 12, "snapshot"), "gleich")));
    }

    @Test
    void aenderungslisteDesAngebotenenUpdates() throws Exception {
        veroeffentliche("v1.2.0", "1.2.0", 10, "release", "/releases/latest/download/");
        UpdateService service = service(5);
        var offer = service.check().offer();
        assertTrue(service.changelogFor(offer).isEmpty(), "Release ohne CHANGELOG.md");

        files.put("/releases/download/v1.2.0/CHANGELOG.md",
                "## 1.2.0 – 2026-12-20\n\n- Änderungen\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals("## 1.2.0 – 2026-12-20\n\n- Änderungen\n", service.changelogFor(offer).orElseThrow());
    }

    @Test
    void aktuellOderNochNichtsVeroeffentlicht() throws Exception {
        assertEquals("noch kein Paket veröffentlicht", service(5).check().message());

        veroeffentliche("v1.2.0", "1.2.0", 10, "release", "/releases/latest/download/");
        Status status = service(10).check();
        assertEquals(State.AKTUELL, status.state());
        assertNull(status.offer());
    }

    @Test
    void falschePruefsummeVerwirftDenDownload() throws Exception {
        veroeffentliche("v1.2.0", "1.2.0", 10, "release", "/releases/latest/download/");
        files.put("/releases/download/v1.2.0/VFS-1.2.0-windows.zip", zip("manipuliert", "VFS.exe"));
        UpdateService service = service(5);
        service.check();

        Status status = service.download();

        assertEquals(State.FEHLER, status.state());
        assertTrue(status.message().contains("Prüfsumme"), status.message());
        assertFalse(Files.exists(tmp.resolve("home/updates/staging")));
    }

    @Test
    void ohneVfsExeDasPaketOhneJava() throws Exception {
        Files.delete(install.resolve("VFS.exe"));
        Path cmd = Files.writeString(install.resolve("VFS-java.cmd"), "alt");
        veroeffentliche("v1.2.0", "1.2.0", 10, "release", "/releases/latest/download/");
        UpdateService service = new UpdateService(new Installed("1.0", 5, "release", "x"), Optional.of(cmd),
                true, tmp.resolve("home"), baseUrl, HttpClient.newHttpClient());

        assertEquals(UpdateService.Variant.WINDOWS_OHNE_JAVA, service.variant());
        service.check();
        assertEquals(State.BEREIT, service.download().state());
        assertEquals("neu 1.2.0 ohne Java",
                Files.readString(tmp.resolve("home/updates/staging/VFS/app/vfs.jar")));
    }

    @Test
    void nurUnterWindowsMitStarterUndAppOrdner() {
        Path exe = install.resolve("VFS.exe");
        Installed installed = new Installed("1.0", 0, "local", "x");
        assertTrue(new UpdateService(installed, Optional.of(exe), true, tmp, baseUrl, null).isAvailable());
        assertFalse(new UpdateService(installed, Optional.of(exe), false, tmp, baseUrl, null).isAvailable());
        assertFalse(new UpdateService(installed, Optional.empty(), true, tmp, baseUrl, null).isAvailable());
        // Starter ohne app\ daneben (z.B. aus der IDE): nichts anbieten
        assertFalse(new UpdateService(installed, Optional.of(tmp.resolve("x/VFS.exe")), true, tmp, baseUrl, null)
                .isAvailable());
    }

    @Test
    void neuesterKandidatMitHoehererBuildNummer() {
        UpdateInfo r10 = info("1.2.0", 10, "release");
        UpdateInfo s12 = info("1.0.12", 12, "snapshot");
        assertEquals(Optional.of(s12), UpdateService.newest(new Installed("1.0", 5, "x", "x"), List.of(r10, s12)));
        assertEquals(Optional.empty(), UpdateService.newest(new Installed("1.0", 12, "x", "x"), List.of(r10, s12)));
        // lokal gebaut (Build 0): jedes veröffentlichte Paket ist neuer
        assertEquals(Optional.of(r10), UpdateService.newest(new Installed("1.0", 0, "local", "x"), List.of(r10)));
    }

    @Test
    void versionAusBuildInfo() {
        Properties props = new Properties();
        props.setProperty("version", "1.0-SNAPSHOT");
        props.setProperty("vfsVersion", "1.2.0");
        props.setProperty("vfsBuild", "42");
        props.setProperty("vfsChannel", "release");
        props.setProperty("vfsCommit", "abc");
        Installed installed = UpdateService.installed(new BuildProperties(props));
        assertEquals(new Installed("1.2.0", 42, "release", "abc"), installed);
        assertEquals("1.2.0 (#42)", installed.label());

        assertEquals("1.0-SNAPSHOT (lokal gebaut)", UpdateService.installed(new BuildProperties(propsLokal())).label());
        assertEquals(0, UpdateService.installed(null).build());
    }

    @Test
    void zipMitPfadNachDraussenWirdAbgelehnt() throws Exception {
        Path zip = tmp.resolve("boese.zip");
        Files.write(zip, zip("x", "../../ausserhalb.txt"));
        assertThrows(IOException.class, () -> UpdateService.unzip(zip, tmp.resolve("ziel")));
        assertFalse(Files.exists(tmp.resolve("ausserhalb.txt")));
    }

    @Test
    void beschreibungMitGefaehrlichenNamenWirdAbgelehnt() {
        assertThrows(IllegalArgumentException.class, () -> new UpdateInfo("1", 1, "release", "c", "../x",
                Map.of("windows", new UpdateInfo.Asset("a.zip", "0".repeat(64)))).validated());
        assertThrows(IllegalArgumentException.class, () -> new UpdateInfo("1", 1, "release", "c", "v1",
                Map.of("windows", new UpdateInfo.Asset("..\\a.zip", "0".repeat(64)))).validated());
        assertThrows(IllegalArgumentException.class, () -> new UpdateInfo("1", 1, "release", "c", "v1",
                Map.of("windows", new UpdateInfo.Asset("a.zip", "kurz"))).validated());
        assertThrows(IllegalArgumentException.class, () -> new UpdateInfo("1", 0, "release", "c", "v1",
                Map.of("windows", new UpdateInfo.Asset("a.zip", "0".repeat(64)))).validated());
    }

    // ── Hilfen ──────────────────────────────────────────────────────────

    private UpdateService service(long installedBuild) {
        return new UpdateService(new Installed("1.0", installedBuild, "release", "x"),
                Optional.of(install.resolve("VFS.exe")), true, tmp.resolve("home"), baseUrl,
                HttpClient.newHttpClient());
    }

    /** Legt Pakete und vfs-update.json so ab, wie der Workflow sie veröffentlicht. */
    private void veroeffentliche(String tag, String version, long build, String channel, String metadataPath)
            throws Exception {
        String full = "VFS-" + version + "-windows.zip";
        String slim = "VFS-" + version + "-windows-ohne-java.zip";
        byte[] fullZip = zip("neu " + version, "VFS.exe");
        byte[] slimZip = zip("neu " + version + " ohne Java", "VFS-java.cmd");
        files.put("/releases/download/" + tag + "/" + full, fullZip);
        files.put("/releases/download/" + tag + "/" + slim, slimZip);
        String json = """
                {"version":"%s","build":%d,"channel":"%s","commit":"abc","tag":"%s","assets":{
                  "windows":{"name":"%s","sha256":"%s"},
                  "windows-ohne-java":{"name":"%s","sha256":"%s"}},"neuesFeld":"wird ignoriert"}
                """.formatted(version, build, channel, tag, full, sha256(fullZip), slim, sha256(slimZip));
        files.put(metadataPath + "vfs-update.json", json.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] zip(String jarContent, String launcherName) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("VFS/"));
            zip.putNextEntry(new ZipEntry("VFS/app/"));
            zip.putNextEntry(new ZipEntry("VFS/app/vfs.jar"));
            zip.write(jarContent.getBytes(StandardCharsets.UTF_8));
            zip.putNextEntry(new ZipEntry(launcherName.startsWith("..") ? launcherName : "VFS/" + launcherName));
            zip.write("starter".getBytes(StandardCharsets.UTF_8));
        }
        return bytes.toByteArray();
    }

    private static String sha256(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    private static UpdateInfo info(String version, long build, String channel) {
        return new UpdateInfo(version, build, channel, "c", "t", Map.of());
    }

    private static Properties propsLokal() {
        Properties props = new Properties();
        props.setProperty("version", "1.0-SNAPSHOT");
        props.setProperty("vfsVersion", "1.0-SNAPSHOT");
        props.setProperty("vfsBuild", "0");
        return props;
    }
}
