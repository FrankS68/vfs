package consulting.segieth;

import java.awt.AWTError;
import java.awt.AWTException;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.EventQueue;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.RenderingHints;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;

/**
 * Symbol im Infobereich (neben der Uhr) für VFS.exe, die ohne Konsolenfenster
 * läuft: Doppelklick öffnet VFS im Browser, das Menü bietet „VFS öffnen“,
 * „Log anzeigen“ und „Beenden“.
 * <p>
 * Ohne Infobereich (kein Desktop, z.B. Server oder Test) tut diese Klasse nichts;
 * VFS läuft dann weiter wie bisher.
 */
@Component
@Profile(DesktopLauncher.PROFILE)
public class DesktopTray {

    private static final Logger log = LoggerFactory.getLogger(DesktopTray.class);

    private final ConfigurableApplicationContext context;
    private final Path logFile;
    private final Path hintMarker;
    private volatile TrayIcon trayIcon;

    public DesktopTray(ConfigurableApplicationContext context, Environment env) {
        this.context = context;
        Path home = Paths.get(System.getProperty("user.home"), ".vfs");
        this.logFile = Paths.get(env.getProperty("logging.file.name", home.resolve("logs").resolve("vfs.log").toString()));
        this.hintMarker = home.resolve("tray-hinweis-gezeigt");
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (!traySupported()) {
            log.info("Kein Infobereich verfügbar, VFS läuft ohne Symbol");
            return;
        }
        EventQueue.invokeLater(this::install);
    }

    /**
     * Gibt es einen Infobereich? Ist eine Anzeige eingestellt, aber nicht erreichbar
     * (z.B. DISPLAY unter Linux ohne laufenden X-Server), wirft AWT statt
     * {@code false} zu liefern; VFS soll dann trotzdem starten.
     */
    static boolean traySupported() {
        try {
            return !GraphicsEnvironment.isHeadless() && SystemTray.isSupported();
        } catch (AWTError | LinkageError e) {
            log.info("Anzeige nicht erreichbar: {}", e.getMessage());
            return false;
        }
    }

    private void install() {
        PopupMenu menu = new PopupMenu();
        menu.add(item("VFS öffnen", () -> DesktopLauncher.openBrowser(DesktopLauncher.URL)));
        menu.add(item("Log anzeigen", this::showLog));
        menu.addSeparator();
        menu.add(item("Beenden", this::quit));

        TrayIcon icon = new TrayIcon(icon(64), "VFS - " + DesktopLauncher.URL, menu);
        icon.setImageAutoSize(true);
        // Doppelklick (Windows) bzw. Klick öffnet den Browser
        icon.addActionListener(e -> DesktopLauncher.openBrowser(DesktopLauncher.URL));
        try {
            SystemTray.getSystemTray().add(icon);
        } catch (AWTException e) {
            log.warn("Symbol im Infobereich nicht möglich: {}", e.getMessage());
            return;
        }
        trayIcon = icon;
        showHintOnce(icon);
    }

    /** Beim ersten Start erklären, wo VFS jetzt steckt; danach nicht mehr. */
    private void showHintOnce(TrayIcon icon) {
        if (Files.exists(hintMarker)) {
            return;
        }
        icon.displayMessage("VFS läuft",
                "VFS läuft im Hintergrund. Über dieses Symbol öffnest oder beendest du VFS.",
                TrayIcon.MessageType.INFO);
        try {
            Files.createDirectories(hintMarker.getParent());
            Files.writeString(hintMarker, "Hinweis zum Symbol im Infobereich wurde angezeigt.\n");
        } catch (IOException e) {
            log.debug("Merker {} nicht geschrieben: {}", hintMarker, e.getMessage());
        }
    }

    private static MenuItem item(String label, Runnable action) {
        MenuItem item = new MenuItem(label);
        item.addActionListener(e -> action.run());
        return item;
    }

    private void showLog() {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        String[] cmd = windows
                ? new String[] { "notepad.exe", logFile.toString() }
                : new String[] { "xdg-open", logFile.toString() };
        try {
            new ProcessBuilder(cmd).start();
        } catch (IOException e) {
            log.warn("Log {} konnte nicht geöffnet werden: {}", logFile, e.getMessage());
        }
    }

    /** Beenden nicht im AWT-Thread: Springs Herunterfahren entfernt dort das Symbol. */
    private void quit() {
        Thread thread = new Thread(() -> {
            log.info("VFS wird über das Symbol im Infobereich beendet");
            System.exit(SpringApplication.exit(context, () -> 0));
        }, "vfs-beenden");
        thread.start();
    }

    @PreDestroy
    void remove() {
        TrayIcon icon = trayIcon;
        if (icon != null) {
            trayIcon = null;
            SystemTray.getSystemTray().remove(icon);
        }
    }

    /** Ordner-Symbol mit „V“, gezeichnet statt als Datei mitgeliefert. */
    static BufferedImage icon(int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        var g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            float s = size / 64f;
            Color back = new Color(0xE0, 0x9A, 0x1F);
            Color front = new Color(0xF6, 0xBE, 0x3C);
            Color line = new Color(0x9A, 0x62, 0x0A);
            // Reiter und Rückwand
            g.setColor(back);
            g.fill(new RoundRectangle2D.Float(4 * s, 8 * s, 24 * s, 12 * s, 6 * s, 6 * s));
            g.fill(new RoundRectangle2D.Float(4 * s, 14 * s, 56 * s, 42 * s, 8 * s, 8 * s));
            // Vorderseite
            RoundRectangle2D.Float body = new RoundRectangle2D.Float(4 * s, 22 * s, 56 * s, 34 * s, 8 * s, 8 * s);
            g.setColor(front);
            g.fill(body);
            g.setColor(line);
            g.setStroke(new BasicStroke(Math.max(1f, 2 * s)));
            g.draw(body);
            // „V“ für VFS
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, Math.round(26 * s)));
            var metrics = g.getFontMetrics();
            int x = Math.round(32 * s - metrics.stringWidth("V") / 2f);
            int y = Math.round(39 * s + (metrics.getAscent() - metrics.getDescent()) / 2f);
            g.setColor(new Color(0x5A, 0x38, 0x05));
            g.drawString("V", x, y);
        } finally {
            g.dispose();
        }
        return img;
    }
}
