package consulting.segieth;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * „In VFS öffnen“ im Kontextmenü des Windows-Explorers, für Ordner, Laufwerke
 * und den Hintergrund eines geöffneten Ordners. Der Eintrag ruft den Starter mit
 * dem Ordner auf ({@code VFS.exe "C:\Fotos"}), {@link DesktopLauncher} öffnet
 * dann den Browser auf diesem Ordner.
 * <p>
 * Eingetragen wird unter {@code HKEY_CURRENT_USER\Software\Classes}, also nur
 * für den eigenen Benutzer und ohne Administratorrechte, per {@code reg import}
 * einer .reg-Datei (vermeidet das fehleranfällige Quoting über die Kommandozeile).
 * <p>
 * Der Starter ist {@code VFS.exe} (jpackage setzt {@code jpackage.app-path})
 * oder {@code VFS-java.cmd} (setzt {@code vfs.launcher}). Ohne einen davon,
 * z.B. beim Start aus der IDE, und außerhalb von Windows ist die Funktion aus.
 */
@Component
@Profile(DesktopLauncher.PROFILE)
public class ExplorerIntegration {

    private static final Logger log = LoggerFactory.getLogger(ExplorerIntegration.class);

    static final String MENU_TEXT = "In VFS öffnen";
    private static final String ROOT = "HKEY_CURRENT_USER\\Software\\Classes\\";
    /** Schlüssel und Platzhalter: %1 = angeklickter Ordner/Laufwerk, %V = geöffneter Ordner */
    private static final String[][] ENTRIES = {
            { "Directory\\shell\\VFS", "%1" },
            { "Drive\\shell\\VFS", "%1" },
            { "Directory\\Background\\shell\\VFS", "%V" },
    };

    private final Optional<String> launcher;
    private final boolean windows;

    public ExplorerIntegration() {
        this(launcher(System.getProperty("jpackage.app-path"), System.getProperty("vfs.launcher")),
                System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win"));
    }

    ExplorerIntegration(Optional<String> launcher, boolean windows) {
        this.launcher = launcher;
        this.windows = windows;
    }

    /** Nur unter Windows und wenn VFS über VFS.exe oder VFS-java.cmd gestartet wurde. */
    public boolean isAvailable() {
        return windows && launcher.isPresent();
    }

    public boolean isRegistered() {
        if (!isAvailable()) {
            return false;
        }
        try {
            Process p = new ProcessBuilder("reg", "query", ROOT + ENTRIES[0][0] + "\\command")
                    .redirectErrorStream(true).start();
            p.getInputStream().transferTo(java.io.OutputStream.nullOutputStream());
            return p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public void register() throws IOException {
        regImport(registerScript(launcher.orElseThrow(() -> new IOException("VFS wurde nicht über VFS.exe oder VFS-java.cmd gestartet"))));
        log.info("Explorer: \"{}\" eingetragen für {}", MENU_TEXT, launcher.get());
    }

    public void unregister() throws IOException {
        regImport(unregisterScript());
        log.info("Explorer: \"{}\" entfernt", MENU_TEXT);
    }

    static Optional<String> launcher(String appPath, String vfsLauncher) {
        if (appPath != null && !appPath.isBlank()) {
            return Optional.of(appPath);
        }
        if (vfsLauncher != null && !vfsLauncher.isBlank()) {
            return Optional.of(vfsLauncher);
        }
        return Optional.empty();
    }

    /** Befehlszeile im Registry-Eintrag; eine .cmd-Datei läuft über cmd.exe. */
    static String commandLine(String launcher, String placeholder) {
        String call = "\"" + launcher + "\" \"" + placeholder + "\"";
        if (launcher.toLowerCase(Locale.ROOT).endsWith(".cmd")) {
            // cmd /c entfernt das äußere Paar Anführungszeichen
            return "cmd.exe /c \"" + call + "\"";
        }
        return call;
    }

    static String registerScript(String launcher) {
        StringBuilder reg = new StringBuilder("Windows Registry Editor Version 5.00\r\n");
        boolean exe = launcher.toLowerCase(Locale.ROOT).endsWith(".exe");
        for (String[] entry : ENTRIES) {
            reg.append("\r\n[").append(ROOT).append(entry[0]).append("]\r\n");
            reg.append("@=").append(quote(MENU_TEXT)).append("\r\n");
            if (exe) {
                reg.append("\"Icon\"=").append(quote(launcher)).append("\r\n");
            }
            reg.append("\r\n[").append(ROOT).append(entry[0]).append("\\command]\r\n");
            reg.append("@=").append(quote(commandLine(launcher, entry[1]))).append("\r\n");
        }
        return reg.toString();
    }

    static String unregisterScript() {
        StringBuilder reg = new StringBuilder("Windows Registry Editor Version 5.00\r\n");
        for (String[] entry : ENTRIES) {
            reg.append("\r\n[-").append(ROOT).append(entry[0]).append("]\r\n");
        }
        return reg.toString();
    }

    /** Zeichenkette im .reg-Format: Backslash und Anführungszeichen maskiert. */
    static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private void regImport(String script) throws IOException {
        if (!isAvailable()) {
            throw new IOException("Explorer-Integration gibt es nur in VFS.exe bzw. VFS-java.cmd unter Windows");
        }
        Path file = Files.createTempFile("vfs-explorer", ".reg");
        try {
            // .reg-Dateien sind UTF-16LE mit BOM, damit Umlaute ankommen
            byte[] bom = { (byte) 0xFF, (byte) 0xFE };
            byte[] text = script.getBytes(StandardCharsets.UTF_16LE);
            byte[] content = new byte[bom.length + text.length];
            System.arraycopy(bom, 0, content, 0, bom.length);
            System.arraycopy(text, 0, content, bom.length, text.length);
            Files.write(file, content);

            Process p = new ProcessBuilder("reg", "import", file.toString()).redirectErrorStream(true).start();
            String output = new String(p.getInputStream().readAllBytes(), java.nio.charset.Charset.defaultCharset()).trim();
            if (!p.waitFor(30, TimeUnit.SECONDS)) {
                p.destroy();
                throw new IOException("reg import antwortet nicht");
            }
            if (p.exitValue() != 0) {
                throw new IOException("reg import fehlgeschlagen: " + output);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("unterbrochen", e);
        } finally {
            Files.deleteIfExists(file);
        }
    }
}
