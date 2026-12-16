package consulting.segieth;

import com.vaadin.flow.theme.lumo.Lumo;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableAsync;

import com.vaadin.flow.component.dependency.StyleSheet;
import com.vaadin.flow.component.page.AppShellConfigurator;
import com.vaadin.flow.component.page.Push;
import com.vaadin.flow.spring.annotation.EnableVaadin;

@SpringBootApplication(scanBasePackages = {
    "consulting.segieth",
    "de.witchcafe.auth"
})
@EntityScan(basePackages = {
    "consulting.segieth",
    "de.witchcafe.auth.domain"
})
@EnableJpaRepositories(basePackages = {
    "consulting.segieth",
    "de.witchcafe.auth.domain"
})
// Vaadin-Routen sonst nur im Paket dieser Klasse; witch-auth bringt /login mit
@EnableVaadin({"consulting.segieth", "de.witchcafe.auth"})
@StyleSheet(Lumo.STYLESHEET)
@StyleSheet(Lumo.UTILITY_STYLESHEET)
@StyleSheet("styles.css")
@EnableAsync
@Push
public class Application implements AppShellConfigurator {

    public static void main(String[] args) {
        if (DesktopLauncher.handOverToRunningInstance(args)) {
            return;
        }
        boolean desktop = DesktopLauncher.isDesktopProfile(args, System.getProperty("spring.profiles.active"),
                System.getenv("SPRING_PROFILES_ACTIVE"));
        if (!desktop) {
            SpringApplication.run(Application.class, args);
            return;
        }
        if (!DesktopSetup.ensureReady()) {
            System.exit(1);
        }
        try {
            // nicht headless: Symbol im Infobereich (DesktopTray) und Meldungsfenster.
            // Ohne Anzeige bleibt es headless, sonst scheitert AWT schon beim Bildskalieren.
            new SpringApplicationBuilder(Application.class).headless(!hasDisplay(System.getenv())).run(args);
        } catch (RuntimeException | Error e) {
            // VFS.exe hat kein Konsolenfenster: Spring meldet den Fehler nur im Log
            DesktopMessages.error("VFS konnte nicht starten", startFailure(e));
            System.exit(1);
        }
    }

    /** Gibt es eine Anzeige? Unter Windows und macOS immer, sonst nur mit X11/Wayland. */
    static boolean hasDisplay(java.util.Map<String, String> env) {
        String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
        if (os.contains("win") || os.contains("mac")) {
            return true;
        }
        return !env.getOrDefault("DISPLAY", "").isBlank() || !env.getOrDefault("WAYLAND_DISPLAY", "").isBlank();
    }

    /** Kurzfassung eines Startfehlers für das Meldungsfenster. */
    static String startFailure(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String reason = root.getMessage() != null ? root.getMessage() : root.getClass().getSimpleName();
        String log = System.getProperty("user.home") + java.io.File.separator + ".vfs"
                + java.io.File.separator + "logs" + java.io.File.separator + "vfs.log";
        return "VFS konnte nicht starten:" + System.lineSeparator() + System.lineSeparator()
                + reason + System.lineSeparator() + System.lineSeparator()
                + "Einzelheiten stehen in" + System.lineSeparator() + log;
    }
}
