package consulting.segieth;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import consulting.segieth.base.ui.TabHandoverView;

/**
 * Start als Desktop-Anwendung (VFS.exe, Spring-Profil {@code desktop}).
 * <ul>
 * <li>Vor dem Spring-Start: Läuft schon eine Instanz, öffnet ein zweiter Start nur
 * den Browser darauf und beendet sich ({@link #handOverToRunningInstance}).</li>
 * <li>Nach dem Spring-Start: Browser auf {@value #URL} öffnen. Vaadins
 * {@code vaadin.launch-browser} wirkt nur im Entwicklungsmodus, nicht im
 * gepackten JAR. War beim letzten Beenden noch ein VFS-Tab offen, lädt der sich
 * von selbst neu; dann kein zweites Fenster ({@link BrowserTabs}).</li>
 * </ul>
 * Ein Ordner als Argument ({@code VFS.exe "C:\Fotos"}, so ruft es „In VFS öffnen“
 * im Explorer auf, siehe {@link ExplorerIntegration}) öffnet den Browser direkt
 * auf diesem Ordner ({@code /?open=...}), in beiden Fällen.
 * <p>
 * Außerhalb des Profils {@code desktop} tut diese Klasse nichts.
 */
@Component
@Profile(DesktopLauncher.PROFILE)
public class DesktopLauncher {

    static final String PROFILE = "desktop";
    /** Fester Port im Desktop-Profil (siehe application-desktop.properties). */
    static final int PORT = 8080;
    static final String URL = "http://localhost:" + PORT + "/";

    private static final Logger log = LoggerFactory.getLogger(DesktopLauncher.class);

    /** So lange wartet ein Start, ob sich ein noch offener Tab zurückmeldet. */
    static final Duration TAB_WAIT = Duration.ofSeconds(10);

    private final BrowserTabs tabs;

    public DesktopLauncher(BrowserTabs tabs) {
        this.tabs = tabs;
    }

    /**
     * Prüft vor dem Spring-Start, ob schon eine VFS-Instanz läuft.
     *
     * @return {@code true}, wenn eine laufende Instanz gefunden und der Browser
     *         darauf geöffnet wurde; der Aufrufer soll sich dann beenden.
     */
    public static boolean handOverToRunningInstance(String[] args) {
        if (!isDesktopProfile(args, System.getProperty("spring.profiles.active"),
                System.getenv("SPRING_PROFILES_ACTIVE"))) {
            return false;
        }
        if (!isPortInUse(PORT)) {
            return false;
        }
        log.info("VFS läuft bereits auf {} - öffne nur den Browser.", URL);
        openBrowser(handoverUrlFor(args));
        return true;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady(ApplicationReadyEvent event) {
        log.info("VFS bereit: {} (Beenden über das Symbol im Infobereich)", URL);
        String[] args = event.getArgs();
        // Ein beim Beenden offener Tab lädt sich von selbst neu und braucht kein
        // zweites Fenster; mit Ordner (Explorer „In VFS öffnen“) bekommt er ihn
        // über die Übergabeseite.
        if (tabs.tabWasOpen()) {
            boolean withFolder = folderArgument(args).isPresent();
            Thread thread = new Thread(() -> {
                if (!tabs.awaitTab(TAB_WAIT)) {
                    openBrowser(urlFor(args));
                } else if (withFolder) {
                    openBrowser(handoverUrlFor(args));
                } else {
                    log.info("Offener Browser-Tab hat sich neu verbunden, kein neues Fenster.");
                }
            }, "vfs-browser");
            thread.setDaemon(true);
            thread.start();
            return;
        }
        openBrowser(urlFor(args));
    }

    /**
     * Starter, über den VFS gerade läuft: {@code VFS.exe} (jpackage setzt
     * {@code jpackage.app-path}) oder {@code VFS-java.cmd} ({@code vfs.launcher});
     * leer beim Start aus der IDE oder per {@code java -jar}.
     */
    public static Optional<String> currentLauncher() {
        return ExplorerIntegration.launcher(System.getProperty("jpackage.app-path"),
                System.getProperty("vfs.launcher"));
    }

    /**
     * Mit Ordner-Argument die Übergabeseite: Sie reicht den Ordner an einen schon
     * offenen VFS-Tab weiter und schließt sich ({@code TabHandoverView}); ohne
     * Ordner wie {@link #urlFor}.
     */
    static String handoverUrlFor(String[] args) {
        return folderArgument(args)
                .map(folder -> URL + TabHandoverView.ROUTE + "?open=" + encode(folder))
                .orElse(URL);
    }

    private static String encode(String folder) {
        return URLEncoder.encode(folder, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** Start-URL: mit Ordner-Argument direkt auf den Ordner, sonst die Startseite. */
    static String urlFor(String[] args) {
        return folderArgument(args)
                .map(folder -> URL + "?open=" + encode(folder))
                .orElse(URL);
    }

    /**
     * Erstes Argument, das keine Option ist, als Ordnerpfad. Windows reicht ein
     * Laufwerk als {@code "C:\"} weiter; der Backslash vor dem schließenden
     * Anführungszeichen maskiert es, an Java kommt {@code C:"} an. Das wird
     * hier wieder zu {@code C:\}.
     */
    static Optional<String> folderArgument(String[] args) {
        if (args == null) {
            return Optional.empty();
        }
        return Arrays.stream(args)
                .filter(a -> a != null && !a.isBlank() && !a.startsWith("-"))
                .findFirst()
                .map(a -> {
                    String folder = a.trim();
                    while (folder.endsWith("\"")) {
                        folder = folder.substring(0, folder.length() - 1);
                    }
                    if (folder.startsWith("\"")) {
                        folder = folder.substring(1);
                    }
                    if (folder.matches("[A-Za-z]:")) {
                        folder += "\\";
                    }
                    return folder;
                })
                .filter(folder -> !folder.isEmpty());
    }

    /** Ist das Profil desktop über Programmargumente, System-Property oder Umgebung aktiv? */
    static boolean isDesktopProfile(String[] args, String sysProp, String env) {
        String prefix = "--spring.profiles.active=";
        boolean inArgs = args != null && Arrays.stream(args)
                .filter(a -> a != null && a.startsWith(prefix))
                .anyMatch(a -> containsProfile(a.substring(prefix.length())));
        return inArgs || containsProfile(sysProp) || containsProfile(env);
    }

    private static boolean containsProfile(String profiles) {
        return profiles != null && Arrays.stream(profiles.split(","))
                .map(String::trim)
                .anyMatch(PROFILE::equalsIgnoreCase);
    }

    private static boolean isPortInUse(int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 500);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Öffnet den Standardbrowser. Ohne java.awt.Desktop, weil Spring Boot
     * java.awt.headless=true setzt.
     */
    static void openBrowser(String url) {
        open(url);
    }

    /**
     * Öffnet eine Datei mit dem Standardprogramm des Rechners (z.B. ein Video im
     * Windows-Player). Nur im Desktop-Betrieb: dort laufen Browser und Server auf
     * demselben Rechner.
     */
    public void openWithSystem(java.nio.file.Path file) {
        open(file.toAbsolutePath().toString());
    }

    private static void open(String url) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String[] cmd;
        if (os.contains("win")) {
            cmd = new String[] { "rundll32", "url.dll,FileProtocolHandler", url };
        } else if (os.contains("mac")) {
            cmd = new String[] { "open", url };
        } else {
            cmd = new String[] { "xdg-open", url };
        }
        try {
            new ProcessBuilder(cmd).inheritIO().start();
        } catch (IOException e) {
            log.warn("Konnte {} nicht öffnen, bitte manuell öffnen ({})", url, e.getMessage());
        }
    }
}
