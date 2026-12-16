package consulting.segieth;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Erster Start von VFS.exe (Profil {@code desktop}), noch vor Spring: legt
 * {@code %USERPROFILE%\.vfs} mit {@code data}, {@code logs} und {@code config}
 * an und dort die Vorlage {@code config\application.properties}, falls sie fehlt.
 * <p>
 * Ohne eingetragenen OAuth-Provider kann VFS nicht starten. Statt Springs
 * Fehlermeldung erklärt VFS dann im Konsolenfenster, was einzutragen ist, öffnet
 * die Datei im Editor und beendet sich.
 */
final class DesktopSetup {

    /** Vorlage im Jar, aus {@code config/application.properties.example} (siehe pom.xml). */
    static final String TEMPLATE = "/vfs-config/application.properties.example";

    private static final Pattern CLIENT_ID =
            Pattern.compile("spring\\.security\\.oauth2\\.client\\.registration\\.([^.]+)\\.client-id");

    enum Result {
        /** Mindestens ein Provider eingetragen: VFS kann starten. */
        READY,
        /** Vorlage gerade angelegt, noch kein Provider eingetragen. */
        CREATED,
        /** Datei vorhanden, aber kein Provider mit client-id eingetragen. */
        INCOMPLETE
    }

    private DesktopSetup() {
    }

    /**
     * Für {@link Application#main}: prüft {@code %USERPROFILE%\.vfs} und erklärt,
     * was fehlt.
     *
     * @return {@code true}, wenn VFS starten kann
     */
    static boolean ensureReady() {
        Path home = Paths.get(System.getProperty("user.home"), ".vfs");
        Path config = configFile(home);
        Result result;
        try {
            result = prepare(home);
        } catch (IOException e) {
            System.err.println("VFS konnte " + home + " nicht anlegen: " + e);
            waitForEnter();
            return false;
        }
        if (result == Result.READY) {
            return true;
        }
        System.out.println(message(result, config));
        openInEditor(config);
        waitForEnter();
        return false;
    }

    static Path configFile(Path home) {
        return home.resolve("config").resolve("application.properties");
    }

    /** Legt die Ordner und, falls nötig, die Vorlage an und prüft die Secrets. */
    static Result prepare(Path home) throws IOException {
        Files.createDirectories(home.resolve("data"));
        Files.createDirectories(home.resolve("logs"));
        Path config = configFile(home);
        Files.createDirectories(config.getParent());
        if (Files.notExists(config)) {
            try (InputStream template = DesktopSetup.class.getResourceAsStream(TEMPLATE)) {
                if (template == null) {
                    throw new IOException("Vorlage " + TEMPLATE + " fehlt im Jar");
                }
                Files.copy(template, config);
            }
            return Result.CREATED;
        }
        return configuredProviders(config).isEmpty() ? Result.INCOMPLETE : Result.READY;
    }

    /** Provider-IDs mit nicht leerer client-id, z. B. {@code google}. */
    static List<String> configuredProviders(Path config) throws IOException {
        Properties props = new Properties();
        // Spring liest .properties als ISO-8859-1
        try (Reader in = Files.newBufferedReader(config, StandardCharsets.ISO_8859_1)) {
            props.load(in);
        }
        return props.stringPropertyNames().stream()
                .filter(key -> !props.getProperty(key).isBlank())
                .map(CLIENT_ID::matcher)
                .filter(Matcher::matches)
                .map(m -> m.group(1))
                .sorted()
                .toList();
    }

    static String message(Result result, Path config) {
        String intro = result == Result.CREATED
                ? "Erster Start von VFS: Die Einstellungen wurden angelegt."
                : "VFS kann noch nicht starten: Es ist kein Login-Anbieter eingetragen.";
        String nl = System.lineSeparator();
        return nl
                + "============================================================" + nl
                + intro + nl + nl
                + "Bitte in" + nl
                + "  " + config + nl
                + "mindestens einen Login-Anbieter (z. B. Google) mit" + nl
                + "client-id und client-secret eintragen, speichern und" + nl
                + "VFS neu starten." + nl + nl
                + "Hast du VFS schon auf einem anderen Rechner eingerichtet," + nl
                + "kannst du die Datei von dort hierher kopieren." + nl
                + "============================================================" + nl;
    }

    /** Öffnet die Datei unter Windows im Editor; sonst steht der Pfad in der Meldung. */
    private static void openInEditor(Path file) {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
            return;
        }
        try {
            new ProcessBuilder("notepad.exe", file.toString()).start();
        } catch (IOException e) {
            System.err.println("Editor konnte nicht geöffnet werden: " + e.getMessage());
        }
    }

    /**
     * Hält das Konsolenfenster von VFS.exe offen, damit die Meldung lesbar bleibt.
     * VFS-java.cmd ({@code vfs.launcher} gesetzt) wartet selbst mit {@code pause}.
     */
    private static void waitForEnter() {
        if (System.getProperty("vfs.launcher") != null || System.console() == null) {
            return;
        }
        System.out.println("Enter drücken zum Schließen.");
        try {
            System.in.read();
        } catch (IOException e) {
            // Fenster schließt sich dann eben sofort
        }
    }
}
