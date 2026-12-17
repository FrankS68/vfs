package consulting.segieth;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.ServiceInitEvent;
import com.vaadin.flow.server.VaadinServiceInitListener;

/**
 * Damit ein Neustart (Update, Beenden und wieder Starten) im schon offenen
 * Browser-Tab weiterläuft statt ein zweites Fenster zu öffnen.
 * <p>
 * Ein offener VFS-Tab versucht nach dem Ende des Servers immer wieder, sich neu
 * zu verbinden, und lädt sich neu, sobald VFS wieder läuft. Darum merkt sich VFS
 * beim Beenden, ob noch Tabs offen waren ({@code ~/.vfs/browser-tab-offen}). Beim
 * nächsten Start wartet {@link DesktopLauncher} dann kurz, ob sich ein Tab
 * zurückmeldet, und öffnet nur sonst den Browser.
 */
@Component
@Profile(DesktopLauncher.PROFILE)
public class BrowserTabs implements VaadinServiceInitListener {

    static final String MARKER = "browser-tab-offen";
    /** So oft versucht ein offener Tab, VFS wieder zu erreichen (Standard: alle 5 s). */
    static final int RECONNECT_INTERVAL_MS = 2000;
    /** Ältere Merker zählen nicht: der Tab ist dann vermutlich längst zu. */
    static final Duration MARKER_MAX_AGE = Duration.ofHours(24);

    private static final Logger log = LoggerFactory.getLogger(BrowserTabs.class);

    private final Path marker;
    /** zur Zeit verbundene Tabs */
    private final AtomicInteger open = new AtomicInteger();
    /** Tabs, die seit dem Start (neu) geladen wurden */
    private final AtomicInteger loaded = new AtomicInteger();

    public BrowserTabs() {
        this(Paths.get(System.getProperty("user.home"), ".vfs", MARKER));
    }

    BrowserTabs(Path marker) {
        this.marker = marker;
    }

    @Override
    public void serviceInit(ServiceInitEvent event) {
        event.getSource().addUIInitListener(e -> {
            UI ui = e.getUI();
            // nach einem Neustart schneller wieder da sein
            ui.getReconnectDialogConfiguration().setReconnectInterval(RECONNECT_INTERVAL_MS);
            opened();
            ui.addDetachListener(d -> closed());
        });
    }

    void opened() {
        open.incrementAndGet();
        loaded.incrementAndGet();
        synchronized (this) {
            notifyAll();
        }
    }

    void closed() {
        open.updateAndGet(n -> Math.max(0, n - 1));
    }

    /** Ganz am Anfang des Beendens, solange die Tabs noch verbunden sind. */
    @EventListener(ContextClosedEvent.class)
    public void rememberOpenTabs() {
        if (open.get() == 0) {
            return;
        }
        try {
            Files.createDirectories(marker.getParent());
            Files.writeString(marker, Instant.now().toString());
        } catch (IOException e) {
            log.debug("{} nicht geschrieben: {}", marker, e.getMessage());
        }
    }

    /**
     * War beim letzten Beenden noch ein Tab offen? Der Merker gilt nur für
     * diesen einen Start und wird dabei gelöscht.
     */
    boolean tabWasOpen() {
        try {
            if (!Files.exists(marker)) {
                return false;
            }
            Instant written = Files.getLastModifiedTime(marker).toInstant();
            Files.delete(marker);
            return written.isAfter(Instant.now().minus(MARKER_MAX_AGE));
        } catch (IOException e) {
            return false;
        }
    }

    /** Wartet, bis sich ein Tab (neu) lädt; {@code false} nach {@code timeout}. */
    boolean awaitTab(Duration timeout) {
        long deadline = System.nanoTime() + timeout.toNanos();
        synchronized (this) {
            while (loaded.get() == 0) {
                long left = deadline - System.nanoTime();
                if (left <= 0) {
                    return false;
                }
                try {
                    wait(Math.max(1, left / 1_000_000));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            return true;
        }
    }
}
