package consulting.segieth.update;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

class UpdateScriptTest {

    private static final Path STAGING = Path.of("C:\\Users\\Juergen\\.vfs\\updates\\staging\\VFS");
    private static final Path INSTALL = Path.of("C:\\Program Files (x86)\\VFS");
    private static final Path LAUNCHER = Path.of("C:\\Program Files (x86)\\VFS\\VFS.exe");

    @Test
    void wartetKopiertUndStartetNeu() {
        String script = UpdateScript.create(4711, STAGING, INSTALL, LAUNCHER);

        assertTrue(script.contains("set \"VFS_PID=4711\"\r\n"));
        assertTrue(script.contains("set \"VFS_STAGING=" + STAGING + "\"\r\n"));
        assertTrue(script.contains("set \"VFS_INSTALL=" + INSTALL + "\"\r\n"));
        assertTrue(script.contains("tasklist /fi \"PID eq %VFS_PID%\""));
        assertTrue(script.contains("robocopy \"%VFS_STAGING%\" \"%VFS_INSTALL%\" /E "));
        assertTrue(script.contains("if errorlevel 8 goto failed"));
        assertTrue(script.contains("start \"\" \"%VFS_LAUNCHER%\""));
        assertTrue(script.contains("chcp 65001"));
        // nichts löschen: kein /MIR, kein /PURGE
        assertFalse(script.contains("/MIR") || script.contains("/PURGE"));
    }

    @Test
    void ohneKlammerbloeckeUndMitCrLf() {
        String script = UpdateScript.create(1, STAGING, INSTALL, LAUNCHER);
        assertTrue(script.endsWith("\r\n"));
        assertFalse(script.replace("\r\n", "").contains("\n"));
        // Klammern nur in den Pfad-Zuweisungen, nie als Block hinter if/goto
        Arrays.stream(script.split("\r\n"))
                .filter(line -> !line.startsWith("set \""))
                .forEach(line -> assertFalse(line.contains("(") || line.contains(")"), line));
    }

    @Test
    void pfadeMitProzentOderAnfuehrungszeichenWerdenAbgelehnt() {
        assertThrows(IllegalArgumentException.class,
                () -> UpdateScript.create(1, Path.of("C:\\%TEMP%\\x"), INSTALL, LAUNCHER));
        assertThrows(IllegalArgumentException.class,
                () -> UpdateScript.create(1, STAGING, Path.of("C:\\a\"b"), LAUNCHER));
    }
}
