package consulting.segieth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;

import org.junit.jupiter.api.Test;

class DesktopTrayTest {

    @Test
    void symbolWirdGezeichnet() {
        BufferedImage icon = DesktopTray.icon(64);
        assertEquals(64, icon.getWidth());
        // Ecke durchsichtig, Mitte (Ordner) gefüllt
        assertEquals(0, icon.getRGB(0, 0) >>> 24);
        assertTrue((icon.getRGB(32, 50) >>> 24) > 200);
    }

    @Test
    void startfehlerNenntUrsacheUndLog() {
        var e = new IllegalStateException("Kontext kaputt",
                new RuntimeException("Port 8080 is already in use"));
        String text = Application.startFailure(e);
        assertTrue(text.contains("Port 8080 is already in use"));
        assertTrue(text.contains("vfs.log"));
    }

    @Test
    void ohneAnzeigeBleibtEsHeadless() {
        String os = System.getProperty("os.name");
        try {
            System.setProperty("os.name", "Linux");
            assertTrue(!Application.hasDisplay(java.util.Map.of()));
            assertTrue(Application.hasDisplay(java.util.Map.of("DISPLAY", ":0")));
            System.setProperty("os.name", "Windows 11");
            assertTrue(Application.hasDisplay(java.util.Map.of()));
        } finally {
            System.setProperty("os.name", os);
        }
    }
}
