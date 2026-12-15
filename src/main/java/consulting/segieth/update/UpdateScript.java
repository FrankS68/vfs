package consulting.segieth.update;

import java.nio.file.Path;
import java.util.List;

/**
 * Das Skript, das ein Update einspielt, während VFS nicht läuft: Laufende
 * Dateien (Jar, EXE, Java-Laufzeit) sind unter Windows gesperrt.
 * <ol>
 * <li>warten, bis der VFS-Prozess beendet ist</li>
 * <li>das ausgepackte Paket mit {@code robocopy} über die Installation kopieren
 * (ohne {@code /MIR}: es wird nichts gelöscht, falls der Ordner mehr enthält)</li>
 * <li>VFS wieder starten, bei einem Fehler in der alten Version</li>
 * </ol>
 * Bewusst ohne Klammerblöcke (Pfade wie {@code C:\Program Files (x86)}) und mit
 * {@code ping} statt {@code timeout}, das bei umgeleiteter Eingabe nicht wartet.
 */
final class UpdateScript {

    private UpdateScript() {
    }

    /**
     * @param pid       Prozess, auf dessen Ende gewartet wird (das laufende VFS)
     * @param staging   ausgepackter Ordner {@code VFS} des neuen Pakets
     * @param installed Ordner der Installation (enthält {@code app\})
     * @param launcher  Starter, mit dem VFS danach wieder gestartet wird
     * @throws IllegalArgumentException bei Zeichen, die im Skript Bedeutung hätten
     */
    static String create(long pid, Path staging, Path installed, Path launcher) {
        for (Path path : List.of(staging, installed, launcher)) {
            String text = path.toString();
            if (text.contains("%") || text.contains("\"") || text.contains("\r") || text.contains("\n")) {
                throw new IllegalArgumentException("Pfad für das Update-Skript ungeeignet: " + text);
            }
        }
        String[] lines = {
                "@echo off",
                // UTF-8, damit Umlaute in Pfaden (z.B. im Benutzernamen) ankommen
                "chcp 65001 >nul",
                "setlocal",
                "set \"VFS_PID=" + pid + "\"",
                "set \"VFS_STAGING=" + staging + "\"",
                "set \"VFS_INSTALL=" + installed + "\"",
                "set \"VFS_LAUNCHER=" + launcher + "\"",
                "echo VFS-Update: warte auf das Ende von VFS ...",
                ":wait",
                "tasklist /fi \"PID eq %VFS_PID%\" /nh | find \" %VFS_PID% \" >nul",
                "if errorlevel 1 goto copy",
                "ping -n 2 127.0.0.1 >nul",
                "goto wait",
                ":copy",
                // Starter-Skript (VFS-java.cmd) kurz nachlaufen lassen
                "ping -n 3 127.0.0.1 >nul",
                "echo VFS-Update: kopiere nach %VFS_INSTALL%",
                "robocopy \"%VFS_STAGING%\" \"%VFS_INSTALL%\" /E /R:10 /W:2 /NFL /NDL /NP",
                // robocopy: 0-7 Erfolg, ab 8 Fehler
                "if errorlevel 8 goto failed",
                "echo VFS-Update: fertig, starte VFS",
                "start \"\" \"%VFS_LAUNCHER%\"",
                "exit /b 0",
                ":failed",
                "echo VFS-Update fehlgeschlagen, VFS startet in der bisherigen Version.",
                "start \"\" \"%VFS_LAUNCHER%\"",
                "exit /b 1",
        };
        return String.join("\r\n", lines) + "\r\n";
    }
}
