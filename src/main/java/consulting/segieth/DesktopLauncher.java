package consulting.segieth;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Arrays;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Start als Desktop-Anwendung (VFS.exe, Spring-Profil {@code desktop}).
 * <ul>
 * <li>Vor dem Spring-Start: Läuft schon eine Instanz, öffnet ein zweiter Start nur
 * den Browser darauf und beendet sich ({@link #handOverToRunningInstance}).</li>
 * <li>Nach dem Spring-Start: Browser auf {@value #URL} öffnen. Vaadins
 * {@code vaadin.launch-browser} wirkt nur im Entwicklungsmodus, nicht im
 * gepackten JAR.</li>
 * </ul>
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
        openBrowser(URL);
        return true;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        log.info("VFS bereit: {} (Schließen dieses Fensters beendet VFS)", URL);
        openBrowser(URL);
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
            log.warn("Browser konnte nicht geöffnet werden, bitte {} manuell öffnen ({})", url, e.getMessage());
        }
    }
}
