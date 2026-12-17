package consulting.segieth.vfs.autotag;

import java.time.LocalDate;
import java.time.Month;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.jspecify.annotations.Nullable;

import consulting.segieth.vfs.autotag.DateHints.YearMonth;
import consulting.segieth.vfs.autotag.Places.Place;

/**
 * Welche Tags eine Datei bekommt, als Pfade im Tag-Baum:
 * <pre>
 * Datum/2019/07 Juli
 * Ort/Griechenland/Chania
 * Kamera/Canon EOS 80D
 * Ordner/Kreta
 * Stichwort/Strand
 * Musik/Interpret/…, Musik/Album/…, Musik/Genre/…
 * </pre>
 */
public final class TagPaths {

    public static final String DATE = "Datum";
    public static final String PLACE = "Ort";
    public static final String CAMERA = "Kamera";
    public static final String FOLDER = "Ordner";
    public static final String KEYWORD = "Stichwort";
    public static final String MUSIC = "Musik";

    private static final int MAX_NAME = 100;

    private TagPaths() {}

    /**
     * @param facts       Metadaten der Datei
     * @param folders     Ordnernamen zwischen Dateisystem-Wurzel und Datei, oberster zuerst
     * @param place       Ort zur GPS-Position oder {@code null}
     */
    public static List<List<String>> of(MediaFacts facts, List<String> folders, @Nullable Place place) {
        List<List<String>> paths = new ArrayList<>();

        YearMonth when = yearMonth(facts.date());
        if (when == null) when = fromFolders(folders);
        if (when != null) {
            paths.add(when.month() == null
                    ? path(DATE, String.valueOf(when.year()))
                    : path(DATE, String.valueOf(when.year()), monthName(when.month())));
        }

        if (place != null) paths.add(path(PLACE, place.country(), place.name()));
        if (facts.camera() != null) paths.add(path(CAMERA, facts.camera()));

        for (String folder : folders) {
            String word = FolderWords.clean(folder);
            if (word != null) add(paths, path(FOLDER, word));
        }
        for (String keyword : facts.keywords()) add(paths, path(KEYWORD, keyword));

        if (facts.artist() != null) paths.add(path(MUSIC, "Interpret", facts.artist()));
        if (facts.album() != null) paths.add(path(MUSIC, "Album", facts.album()));
        if (facts.genre() != null) paths.add(path(MUSIC, "Genre", facts.genre()));

        paths.removeIf(p -> p.stream().anyMatch(String::isEmpty));
        return paths;
    }

    /** „07 Juli“: die Zahl vorne hält die Monate im Tag-Baum in der richtigen Reihenfolge. */
    static String monthName(int month) {
        return String.format("%02d %s", month, Month.of(month).getDisplayName(TextStyle.FULL, Locale.GERMAN));
    }

    private static @Nullable YearMonth yearMonth(@Nullable LocalDate date) {
        return date == null ? null : new YearMonth(date.getYear(), date.getMonthValue());
    }

    /** Datum aus dem tiefsten Ordner, der eines im Namen trägt. */
    private static @Nullable YearMonth fromFolders(List<String> folders) {
        for (int i = folders.size() - 1; i >= 0; i--) {
            YearMonth ym = DateHints.yearMonthIn(folders.get(i));
            if (ym != null) return ym;
        }
        return null;
    }

    private static List<String> path(String... parts) {
        List<String> path = new ArrayList<>();
        for (String part : parts) path.add(name(part));
        return path;
    }

    /** Ein Tag-Name ohne Schrägstriche (die trennen im Tag-Dialog Ebenen). */
    static String name(String raw) {
        String n = raw.replace('/', '-').replace('\\', '-').replaceAll("\\s+", " ").strip();
        return n.length() > MAX_NAME ? n.substring(0, MAX_NAME).strip() : n;
    }

    private static void add(List<List<String>> paths, List<String> path) {
        if (!paths.contains(path)) paths.add(path);
    }
}
