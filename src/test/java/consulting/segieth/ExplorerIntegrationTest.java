package consulting.segieth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;

class ExplorerIntegrationTest {

    @Test
    void befehlszeileFuerExeUndCmd() {
        assertEquals("\"C:\\Apps\\VFS\\VFS.exe\" \"%1\"",
                ExplorerIntegration.commandLine("C:\\Apps\\VFS\\VFS.exe", "%1"));
        assertEquals("cmd.exe /c \"\"C:\\Apps\\VFS\\VFS-java.cmd\" \"%V\"\"",
                ExplorerIntegration.commandLine("C:\\Apps\\VFS\\VFS-java.cmd", "%V"));
    }

    @Test
    void regDateiTraegtOrdnerLaufwerkUndHintergrundEin() {
        String reg = ExplorerIntegration.registerScript("C:\\Program Files (x86)\\VFS\\VFS.exe");

        assertTrue(reg.startsWith("Windows Registry Editor Version 5.00\r\n"));
        assertTrue(reg.contains("[HKEY_CURRENT_USER\\Software\\Classes\\Directory\\shell\\VFS]\r\n@=\"In VFS öffnen\""));
        assertTrue(reg.contains("\"Icon\"=\"C:\\\\Program Files (x86)\\\\VFS\\\\VFS.exe\""));
        assertTrue(reg.contains("[HKEY_CURRENT_USER\\Software\\Classes\\Directory\\shell\\VFS\\command]\r\n"
                + "@=\"\\\"C:\\\\Program Files (x86)\\\\VFS\\\\VFS.exe\\\" \\\"%1\\\"\""));
        assertTrue(reg.contains("[HKEY_CURRENT_USER\\Software\\Classes\\Drive\\shell\\VFS\\command]"));
        assertTrue(reg.contains("[HKEY_CURRENT_USER\\Software\\Classes\\Directory\\Background\\shell\\VFS\\command]\r\n"
                + "@=\"\\\"C:\\\\Program Files (x86)\\\\VFS\\\\VFS.exe\\\" \\\"%V\\\"\""));
        // nur für den eigenen Benutzer
        assertFalse(reg.contains("HKEY_LOCAL_MACHINE"));
    }

    @Test
    void cmdStarterOhneIcon() {
        assertFalse(ExplorerIntegration.registerScript("C:\\VFS\\VFS-java.cmd").contains("\"Icon\""));
    }

    @Test
    void entfernenLoeschtAlleDreiSchluessel() {
        String reg = ExplorerIntegration.unregisterScript();
        assertTrue(reg.contains("[-HKEY_CURRENT_USER\\Software\\Classes\\Directory\\shell\\VFS]"));
        assertTrue(reg.contains("[-HKEY_CURRENT_USER\\Software\\Classes\\Drive\\shell\\VFS]"));
        assertTrue(reg.contains("[-HKEY_CURRENT_USER\\Software\\Classes\\Directory\\Background\\shell\\VFS]"));
    }

    @Test
    void nurUnterWindowsMitStarter() {
        assertEquals(Optional.of("C:\\VFS\\VFS.exe"), ExplorerIntegration.launcher("C:\\VFS\\VFS.exe", "x.cmd"));
        assertEquals(Optional.of("C:\\VFS\\VFS-java.cmd"), ExplorerIntegration.launcher(null, "C:\\VFS\\VFS-java.cmd"));
        assertEquals(Optional.empty(), ExplorerIntegration.launcher(null, ""));

        assertTrue(new ExplorerIntegration(Optional.of("C:\\VFS\\VFS.exe"), true).isAvailable());
        assertFalse(new ExplorerIntegration(Optional.of("/opt/vfs/bin/VFS"), false).isAvailable());
        assertFalse(new ExplorerIntegration(Optional.empty(), true).isAvailable());
        assertFalse(new ExplorerIntegration(Optional.empty(), true).isRegistered());
    }
}
