package consulting.segieth.update;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * Beschreibung eines Updates, wie sie der Workflow {@code windows-paket.yml} als
 * {@code vfs-update.json} an jedes GitHub-Release hängt.
 *
 * @param version Anzeigeversion, z.B. {@code 1.2.0} oder {@code 1.0.57}
 * @param build   Laufnummer des Workflows; entscheidet, was neuer ist
 * @param channel {@code release} oder {@code snapshot}
 * @param commit  Git-Commit, aus dem gebaut wurde
 * @param tag     Tag des GitHub-Releases, unter dem die Dateien liegen
 * @param assets  Pakete je Variante ({@code windows}, {@code windows-ohne-java})
 */
public record UpdateInfo(String version, long build, String channel, String commit, String tag,
        Map<String, Asset> assets) {

    public record Asset(String name, String sha256) {
    }

    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9._-]+");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-fA-F]{64}");

    /** Text für die Oberfläche, z.B. „1.2.0“ oder „Snapshot #57“. */
    public String label() {
        return "snapshot".equals(channel) ? "Snapshot #" + build : version;
    }

    /**
     * Prüft die Angaben, bevor daraus URLs und Dateinamen werden: Tag und
     * Dateinamen nur aus harmlosen Zeichen (kein {@code /}, {@code \}, {@code ..}),
     * Prüfsumme als SHA-256.
     *
     * @throws IllegalArgumentException bei ungültigen Angaben
     */
    public UpdateInfo validated() {
        if (build <= 0) {
            throw new IllegalArgumentException("Build-Nummer fehlt");
        }
        if (version == null || version.isBlank()) {
            throw new IllegalArgumentException("Version fehlt");
        }
        requireSafe(tag, "Tag");
        if (assets == null || assets.isEmpty()) {
            throw new IllegalArgumentException("keine Pakete");
        }
        assets.values().forEach(asset -> {
            requireSafe(asset.name(), "Dateiname");
            if (asset.name().contains("..")) {
                throw new IllegalArgumentException("Dateiname ungültig: " + asset.name());
            }
            if (asset.sha256() == null || !SHA256.matcher(asset.sha256()).matches()) {
                throw new IllegalArgumentException("Prüfsumme ungültig für " + asset.name());
            }
        });
        return this;
    }

    private static void requireSafe(String value, String what) {
        if (value == null || !SAFE_NAME.matcher(value).matches()) {
            throw new IllegalArgumentException(what + " ungültig: " + value);
        }
    }
}
