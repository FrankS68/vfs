package consulting.segieth;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
}
