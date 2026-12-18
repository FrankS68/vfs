package consulting.segieth.vfs.drive;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * Die Änderungsdateien eines Laufwerks im Ordner {@code .vfs} des Wurzelordners: jeder
 * Rechner schreibt nur in seine eigene Datei {@code <rechner>.properties}, was sich bei ihm
 * geändert hat, und liest die Dateien der anderen. Dort steht auch, wie weit er die anderen
 * schon gelesen hat; was alle gelesen haben, löscht der Schreiber wieder. Die Datei bleibt so
 * klein.
 * <pre>
 * rechner=spiekeroog
 * aktiv=2026-12-18T16:40:00
 * geloescht.bis=40
 * gelesen.b7e2c1d0=17
 * 41=2024/Sylt/IMG_1.jpg|bewertung/google_123|=|2026-12-18T16:30:00|KEEP|Frank
 * 42=2024/Sylt|sperre|=|2026-12-18T16:32:00|google_123
 * </pre>
 * Ein Eintrag: Pfad relativ zum Laufwerk (mit {@code /}), Teil, {@code =} (so ist es jetzt)
 * oder {@code +} (zusammenführen, beim ersten Abgleich), Zeitpunkt der Änderung, dann die
 * Daten. {@code \} und {@code |} in Feldern stehen mit {@code \} davor. Ohne Daten heißt: weg.
 */
public final class DriveInfoFile {

    public static final String DIR = ".vfs";
    public static final String SUFFIX = ".properties";
    /** Der Wurzelordner selbst. */
    public static final String ROOT = ".";

    public static final String TAGS = "tags/";
    public static final String VOTE = "bewertung/";
    public static final String AI = "ki/";
    public static final String SUGGESTIONS = "vorschlaege/";
    public static final String FACE = "gesicht";
    public static final String LOCK = "sperre";

    private static final List<String> PER_USER = List.of(TAGS, VOTE, AI, SUGGESTIONS);

    private static final String HEADER = """
            VFS: Änderungen an Tags, Bewertungen, KI-Sperren, Gesichtern und KI-Vorschlägen, die
            dieser Rechner gemacht hat und die andere Rechner mit VFS noch nicht gelesen haben.
            VFS schreibt die Datei selbst, bitte nicht von Hand ändern.""";

    /** Eine Änderung: so sieht der Teil {@code part} der Datei {@code rel} jetzt aus. */
    public record Entry(String rel, String part, boolean merge, LocalDateTime changed, List<String> data) {
        public Entry {
            changed = changed.truncatedTo(ChronoUnit.MILLIS);
            data = List.copyOf(data);
        }
    }

    /** Die Datei eines Rechners. */
    public static final class Journal {
        final String id;
        String name = "";
        @Nullable LocalDateTime active;
        long deletedUpTo;
        /** Laufende Nummer → Eintrag (kodiert). */
        final TreeMap<Long, String> entries = new TreeMap<>();
        /** Rechner → bis zu welcher Nummer dieser Rechner dessen Einträge gelesen hat. */
        final Map<String, Long> read = new HashMap<>();
        /** Rechner → ab welcher Nummer der vollständige Stand für ihn steht. */
        final Map<String, Long> full = new HashMap<>();

        public Journal(String id) {
            this.id = id;
        }

        public String id() { return id; }
        public String name() { return name; }
        public @Nullable LocalDateTime active() { return active; }
        public long deletedUpTo() { return deletedUpTo; }
        public TreeMap<Long, String> entries() { return entries; }
        public Map<String, Long> read() { return read; }
        public Map<String, Long> full() { return full; }

        /** Nächste freie Nummer. */
        public long next() {
            return Math.max(deletedUpTo, entries.isEmpty() ? 0 : entries.lastKey()) + 1;
        }

        public long append(Entry entry) {
            long seq = next();
            entries.put(seq, encode(entry));
            return seq;
        }

        static Journal parse(String id, Properties props) {
            Journal j = new Journal(id);
            for (String key : props.stringPropertyNames()) {
                String value = props.getProperty(key).strip();
                try {
                    if (key.equals("rechner")) j.name = value;
                    else if (key.equals("aktiv")) j.active = LocalDateTime.parse(value);
                    else if (key.equals("geloescht.bis")) j.deletedUpTo = Long.parseLong(value);
                    else if (key.startsWith("gelesen.")) j.read.put(key.substring(8), Long.parseLong(value));
                    else if (key.startsWith("voll.")) j.full.put(key.substring(5), Long.parseLong(value));
                    else if (!key.isEmpty() && key.chars().allMatch(Character::isDigit)) {
                        j.entries.put(Long.parseLong(key), props.getProperty(key));
                    }
                } catch (RuntimeException e) {
                    // kaputte Zeile überspringen
                }
            }
            return j;
        }

        Properties toProperties() {
            Properties props = new Properties();
            props.setProperty("rechner", name);
            if (active != null) props.setProperty("aktiv", active.truncatedTo(ChronoUnit.SECONDS).toString());
            props.setProperty("geloescht.bis", Long.toString(deletedUpTo));
            read.forEach((peer, seq) -> props.setProperty("gelesen." + peer, Long.toString(seq)));
            full.forEach((peer, seq) -> props.setProperty("voll." + peer, Long.toString(seq)));
            entries.forEach((seq, entry) -> props.setProperty(Long.toString(seq), entry));
            return props;
        }

        /** Gleicher Inhalt, abgesehen davon, wann der Rechner zuletzt aktiv war. */
        boolean sameAs(Journal other) {
            return name.equals(other.name) && deletedUpTo == other.deletedUpTo && entries.equals(other.entries)
                    && read.equals(other.read) && full.equals(other.full);
        }

        Journal copy() {
            Journal c = parse(id, toProperties());
            c.active = active;
            return c;
        }
    }

    private DriveInfoFile() {
    }

    public static Path dir(Path root) {
        return root.resolve(DIR);
    }

    public static Path file(Path root, String id) {
        return dir(root).resolve(id + SUFFIX);
    }

    public static boolean isPart(String part) {
        if (part.equals(FACE) || part.equals(LOCK)) return true;
        return PER_USER.stream().anyMatch(p -> part.startsWith(p) && part.length() > p.length());
    }

    /** Benutzer eines Teils wie {@code bewertung/google_123}, sonst {@code null}. */
    public static @Nullable String user(String part) {
        int slash = part.indexOf('/');
        return slash < 0 ? null : part.substring(slash + 1);
    }

    public static String encode(Entry e) {
        List<String> fields = new ArrayList<>(List.of(e.rel(), e.part(), e.merge() ? "+" : "=", e.changed().toString()));
        fields.addAll(e.data());
        return join(fields);
    }

    public static @Nullable Entry decode(String text) {
        List<String> f = split(text);
        if (f.size() < 4 || !isPart(f.get(1))) return null;
        try {
            return new Entry(f.get(0), f.get(1), "+".equals(f.get(2)), LocalDateTime.parse(f.get(3).strip()),
                    f.subList(4, f.size()));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    static String join(List<String> fields) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < fields.size(); i++) {
            if (i > 0) sb.append('|');
            for (char c : fields.get(i).toCharArray()) {
                if (c == '|' || c == '\\') sb.append('\\');
                sb.append(c);
            }
        }
        return sb.toString();
    }

    static List<String> split(String text) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length()) {
                current.append(text.charAt(++i));
            } else if (c == '|') {
                parts.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        parts.add(current.toString());
        return parts;
    }

    /** Pfad relativ zum Laufwerk, mit {@code /}; der Wurzelordner selbst ist {@link #ROOT}. */
    public static @Nullable String rel(Path root, Path path) {
        Path r = root.toAbsolutePath().normalize();
        Path p = path.toAbsolutePath().normalize();
        if (!p.startsWith(r)) return null;
        Path relative = r.relativize(p);
        if (relative.toString().isEmpty()) return ROOT;
        List<String> names = new ArrayList<>();
        relative.forEach(n -> names.add(n.toString()));
        return String.join("/", names);
    }

    public static Path resolve(Path root, String rel) {
        if (rel.equals(ROOT)) return root.normalize();
        Path p = root;
        for (String name : rel.split("/")) {
            if (!name.isEmpty()) p = p.resolve(name);
        }
        return p.normalize();
    }

    /** Ordner, in dem {@code rel} liegt ({@link #ROOT} für den Wurzelordner und was direkt darin liegt). */
    public static String parent(String rel) {
        int slash = rel.lastIndexOf('/');
        return slash < 0 ? ROOT : rel.substring(0, slash);
    }

    public static Journal read(Path file, String id) throws IOException {
        Properties props = new Properties();
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            props.load(in);
        }
        return Journal.parse(id, props);
    }

    /**
     * Schreibt erst in eine Hilfsdatei und tauscht sie dann aus: ein anderer Rechner liest
     * nie eine halbe Datei. Der Ordner {@code .vfs} wird unter Windows versteckt.
     */
    public static void write(Path root, Journal journal) throws IOException {
        Path dir = dir(root);
        if (!Files.isDirectory(dir)) {
            Files.createDirectories(dir);
            hide(dir);
        }
        Path target = file(root, journal.id());
        Path tmp = dir.resolve(journal.id() + "." + UUID.randomUUID().toString().substring(0, 8) + ".tmp");
        try {
            // Java schreibt die Schlüssel sortiert
            try (Writer out = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                journal.toProperties().store(out, HEADER);
            }
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static void hide(Path dir) {
        try {
            Files.setAttribute(dir, "dos:hidden", true);
        } catch (IOException | RuntimeException e) {
            // kein Windows-Dateisystem: ein Name mit Punkt ist dort ohnehin versteckt
        }
    }
}
