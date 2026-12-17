package consulting.segieth.changelog;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Die Änderungsliste {@code CHANGELOG.md}: ein Abschnitt je Version
 * ({@code ## 1.2.0 – 2026-12-20}) und darüber {@code ## Unveröffentlicht} für
 * das, was seit dem letzten Release dazugekommen ist. Die Datei liegt im Jar,
 * beschreibt also genau den Stand, der gerade läuft.
 */
public record Changelog(List<Section> sections) {

    /** Name der Datei im Jar (Wurzel des Klassenpfads) und am GitHub-Release. */
    public static final String FILE = "CHANGELOG.md";

    private static final Pattern VERSION = Pattern.compile("^(\\d+\\.\\d+\\.\\d+)\\b");

    /**
     * @param heading Überschrift ohne {@code ## }
     * @param version {@code 1.2.0}, oder {@code null} für „Unveröffentlicht“
     * @param body    Markdown unter der Überschrift
     */
    public record Section(String heading, String version, String body) {
        public boolean unreleased() {
            return version == null;
        }

        public boolean isEmpty() {
            return body.isBlank();
        }
    }

    public static Changelog parse(String markdown) {
        List<Section> sections = new ArrayList<>();
        String heading = null;
        StringBuilder body = new StringBuilder();
        for (String line : markdown.replace("\r\n", "\n").split("\n", -1)) {
            if (line.startsWith("## ")) {
                if (heading != null) {
                    sections.add(section(heading, body));
                }
                heading = line.substring(3).trim();
                body.setLength(0);
            } else if (heading != null) {
                body.append(line).append('\n');
            }
        }
        if (heading != null) {
            sections.add(section(heading, body));
        }
        return new Changelog(List.copyOf(sections));
    }

    private static Section section(String heading, StringBuilder body) {
        Matcher m = VERSION.matcher(heading);
        return new Section(heading, m.find() ? m.group(1) : null, body.toString().strip());
    }

    /** Die Liste aus dem Jar; leer, wenn sie fehlt (z.B. in Tests ohne Build). */
    public static Changelog bundled() {
        try (InputStream in = Changelog.class.getResourceAsStream("/" + FILE)) {
            return in == null ? new Changelog(List.of()) : parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            return new Changelog(List.of());
        }
    }

    public Optional<Section> version(String version) {
        return sections.stream().filter(s -> version != null && version.equals(s.version())).findFirst();
    }

    /** Abschnitte mit Inhalt, in der Reihenfolge der Datei (neueste zuerst). */
    public List<Section> nonEmpty() {
        return sections.stream().filter(s -> !s.isEmpty()).toList();
    }

    /**
     * Was {@code newer} mehr hat als diese Liste: Abschnitte, die hier fehlen
     * oder anderen Text haben. So zeigt die Seite vor einem Update, was es bringt.
     */
    public List<Section> newIn(Changelog newer) {
        Map<String, String> known = sections.stream()
                .collect(Collectors.toMap(Changelog::key, Section::body, (a, b) -> a));
        return newer.nonEmpty().stream()
                .filter(s -> !s.body().equals(known.get(key(s))))
                .toList();
    }

    private static String key(Section section) {
        return section.version() != null ? section.version() : section.heading();
    }
}
