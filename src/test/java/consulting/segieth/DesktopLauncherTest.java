package consulting.segieth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;

class DesktopLauncherTest {

    @Test
    void erkenntDesktopProfilInArgumenten() {
        assertTrue(DesktopLauncher.isDesktopProfile(
                new String[] { "--spring.profiles.active=desktop" }, null, null));
        assertTrue(DesktopLauncher.isDesktopProfile(
                new String[] { "--foo", "--spring.profiles.active=dev, desktop" }, null, null));
    }

    @Test
    void erkenntDesktopProfilAusPropertyUndUmgebung() {
        assertTrue(DesktopLauncher.isDesktopProfile(new String[0], "desktop", null));
        assertTrue(DesktopLauncher.isDesktopProfile(null, null, "prod,desktop"));
    }

    @Test
    void ohneDesktopProfilKeineUebergabe() {
        assertFalse(DesktopLauncher.isDesktopProfile(new String[0], null, null));
        assertFalse(DesktopLauncher.isDesktopProfile(
                new String[] { "--spring.profiles.active=desktopx" }, "dev", ""));
        // ohne Profil desktop darf main nie abbrechen, auch wenn 8080 belegt ist
        assertFalse(DesktopLauncher.handOverToRunningInstance(new String[0]));
    }

    @Test
    void ordnerArgumentAusDemExplorer() {
        assertEquals(Optional.of("C:\\Fotos\\Urlaub 2024"), DesktopLauncher.folderArgument(
                new String[] { "--spring.profiles.active=desktop", "C:\\Fotos\\Urlaub 2024" }));
        // "C:\" kommt wegen des maskierten Anführungszeichens als C:" an
        assertEquals(Optional.of("C:\\"), DesktopLauncher.folderArgument(new String[] { "C:\"" }));
        assertEquals(Optional.of("D:\\"), DesktopLauncher.folderArgument(new String[] { "D:" }));
        assertEquals(Optional.empty(), DesktopLauncher.folderArgument(new String[] { "--debug" }));
        assertEquals(Optional.empty(), DesktopLauncher.folderArgument(null));
    }

    @Test
    void startUrlMitOrdner() {
        assertEquals("http://localhost:8080/", DesktopLauncher.urlFor(new String[0]));
        assertEquals("http://localhost:8080/?open=C%3A%5CFotos%5CUrlaub%202024",
                DesktopLauncher.urlFor(new String[] { "C:\\Fotos\\Urlaub 2024" }));
        assertEquals("http://localhost:8080/uebergabe?open=C%3A%5CFotos%5CUrlaub%202024",
                DesktopLauncher.handoverUrlFor(new String[] { "C:\\Fotos\\Urlaub 2024" }));
        assertEquals("http://localhost:8080/", DesktopLauncher.handoverUrlFor(new String[0]));
    }
}
