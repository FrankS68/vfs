package consulting.segieth;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Neustart im offenen Tab: Merker beim Beenden, Warten beim Start. */
class BrowserTabsTest {

    @TempDir
    Path tmp;

    @Test
    void merktSichOffeneTabsNurFuerDenNaechstenStart() {
        Path marker = tmp.resolve(".vfs").resolve(BrowserTabs.MARKER);
        BrowserTabs alt = new BrowserTabs(marker);
        alt.opened();
        alt.rememberOpenTabs();
        assertTrue(Files.exists(marker));

        BrowserTabs neu = new BrowserTabs(marker);
        assertTrue(neu.tabWasOpen());
        assertFalse(neu.tabWasOpen(), "der Merker gilt nur einmal");
    }

    @Test
    void ohneOffenenTabKeinMerker() {
        Path marker = tmp.resolve(BrowserTabs.MARKER);
        BrowserTabs tabs = new BrowserTabs(marker);
        tabs.opened();
        tabs.closed();
        tabs.rememberOpenTabs();
        assertFalse(Files.exists(marker));
        assertFalse(tabs.tabWasOpen());
    }

    @Test
    void alterMerkerZaehltNicht() throws Exception {
        Path marker = Files.writeString(tmp.resolve(BrowserTabs.MARKER), "x");
        Files.setLastModifiedTime(marker, FileTime.from(Instant.now().minus(Duration.ofDays(3))));
        assertFalse(new BrowserTabs(marker).tabWasOpen());
        assertFalse(Files.exists(marker));
    }

    @Test
    void wartetAufDenTab() throws Exception {
        BrowserTabs tabs = new BrowserTabs(tmp.resolve(BrowserTabs.MARKER));
        assertFalse(tabs.awaitTab(Duration.ofMillis(100)));

        Thread reload = new Thread(() -> {
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                return;
            }
            tabs.opened();
        });
        reload.start();
        long start = System.nanoTime();
        assertTrue(tabs.awaitTab(Duration.ofSeconds(5)));
        assertTrue(Duration.ofNanos(System.nanoTime() - start).toMillis() < 4000, "kehrt sofort zurück");
    }
}
