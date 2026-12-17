package consulting.segieth.vfs.autotag;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * Macht aus Ordnernamen Schlagworte: {@code D:\Fotos\2019-07 Kreta\Strand} wird
 * zu „Kreta“ und „Strand“. Datumsangaben fallen weg (die liefert das Datum),
 * ebenso Namen ohne Aussage wie „DCIM“, „100CANON“ oder „Neuer Ordner“.
 */
public final class FolderWords {

    private static final Set<String> GENERIC = Set.of(
            "dcim", "camera", "kamera", "camera roll", "eigene aufnahmen",
            "bilder", "eigene bilder", "fotos", "photos", "pictures", "my pictures", "images", "img",
            "videos", "video", "eigene videos", "my videos", "filme", "movies",
            "musik", "music", "eigene musik", "my music", "audio",
            "neuer ordner", "new folder", "ordner", "folder",
            "sonstiges", "diverses", "misc", "various", "neu", "new", "alt", "old",
            "temp", "tmp", "backup", "sicherung", "download", "downloads", "desktop",
            "dokumente", "documents", "export", "import", "upload", "uploads", "sortieren", "unsortiert");

    /** Kamera-Ordner wie 100CANON, 101MSDCF, 100APPLE, 100_FUJI, 100ANDRO. */
    private static final Pattern CAMERA_FOLDER = Pattern.compile("\\d{3}[_ ]?[A-Za-z]{4,5}");

    private static final int MAX_LENGTH = 80;

    private FolderWords() {}

    /**
     * Schlagworte aus den Ordnern zwischen der Wurzel des Dateisystems und der Datei.
     *
     * @param rootAddress Adresse des Dateisystems (dessen eigener Name zählt nicht)
     * @param fileAddress Adresse der Datei
     */
    public static List<String> between(String rootAddress, String fileAddress) {
        List<String> words = new ArrayList<>();
        for (String folder : foldersBetween(rootAddress, fileAddress)) {
            String word = clean(folder);
            if (word != null && !words.contains(word)) words.add(word);
        }
        return words;
    }

    /** Ordnernamen zwischen Wurzel und Datei, oberster zuerst; Windows- und Unix-Pfade. */
    public static List<String> foldersBetween(String rootAddress, String fileAddress) {
        String root = trimSeparators(rootAddress);
        String file = fileAddress;
        if (!file.regionMatches(true, 0, root, 0, root.length())) return List.of();
        String rest = file.substring(root.length());
        boolean rootIsDir = root.endsWith("/") || root.endsWith("\\");
        if (!rootIsDir && !rest.isEmpty() && rest.charAt(0) != '\\' && rest.charAt(0) != '/') {
            return List.of(); // D:\Fotos2\… liegt nicht unter D:\Fotos
        }
        String[] parts = rest.split("[\\\\/]+");
        List<String> folders = new ArrayList<>();
        // letzter Teil ist der Dateiname
        for (int i = 0; i < parts.length - 1; i++) {
            if (!parts[i].isBlank()) folders.add(parts[i]);
        }
        return folders;
    }

    /** Schlagwort aus einem Ordnernamen oder {@code null}, wenn er keine Aussage hat. */
    public static @Nullable String clean(String folderName) {
        String s = DateHints.withoutDates(folderName);
        s = s.replace('_', ' ')
             .replaceAll("\\s*[-–.,;]+\\s*$", "")
             .replaceAll("^\\s*[-–.,;]+\\s*", "")
             .replaceAll("\\s+", " ")
             .strip();
        if (s.length() < 2) return null;
        if (s.chars().noneMatch(Character::isLetter)) return null;
        if (CAMERA_FOLDER.matcher(s).matches()) return null;
        if (GENERIC.contains(s.toLowerCase(Locale.ROOT))) return null;
        if (s.length() > MAX_LENGTH) s = s.substring(0, MAX_LENGTH).strip();
        return s;
    }

    private static String trimSeparators(String path) {
        String p = path;
        while (p.length() > 1 && (p.endsWith("\\") || p.endsWith("/"))) {
            p = p.substring(0, p.length() - 1);
        }
        return p;
    }
}
