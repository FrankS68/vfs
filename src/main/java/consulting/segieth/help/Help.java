package consulting.segieth.help;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Die Hilfe hinter „Wie geht das?“ aus {@code help/hilfe.md} im Jar: ein Thema je
 * {@code ## Titel}. Die Zeile {@code Seiten: "", gallery} direkt darunter nennt die
 * Routen, auf denen das Thema zuerst gezeigt wird ({@code ""} ist der Tree).
 */
public record Help(List<Topic> topics) {

    public static final String FILE = "help/hilfe.md";

    private static final String PAGES = "Seiten:";

    /** Ein Thema: Titel, Routen, auf die es passt, und der Text in Markdown. */
    public record Topic(String title, Set<String> pages, String body) {

        /** Kommt jedes Wort der Suche in Titel oder Text vor? */
        public boolean matches(String query) {
            String text = (title + "\n" + body).toLowerCase(Locale.GERMAN);
            return Arrays.stream(query.toLowerCase(Locale.GERMAN).trim().split("\\s+"))
                    .allMatch(text::contains);
        }
    }

    public static Help parse(String markdown) {
        List<Topic> topics = new ArrayList<>();
        String title = null;
        Set<String> pages = Set.of();
        StringBuilder body = new StringBuilder();
        boolean comment = false;
        for (String line : markdown.replace("\r\n", "\n").split("\n", -1)) {
            if (comment || line.startsWith("<!--")) {
                comment = !line.contains("-->");
                continue;
            }
            if (line.startsWith("## ")) {
                if (title != null) topics.add(new Topic(title, pages, body.toString().strip()));
                title = line.substring(3).strip();
                pages = Set.of();
                body.setLength(0);
            } else if (title != null && body.isEmpty() && pages.isEmpty() && line.startsWith(PAGES)) {
                pages = pages(line.substring(PAGES.length()));
            } else if (title != null) {
                body.append(line).append('\n');
            }
        }
        if (title != null) topics.add(new Topic(title, pages, body.toString().strip()));
        return new Help(List.copyOf(topics));
    }

    private static Set<String> pages(String list) {
        return Arrays.stream(list.split(","))
                .map(String::strip)
                .filter(s -> !s.isEmpty())
                .map(s -> s.replace("\"", ""))
                .collect(Collectors.toUnmodifiableSet());
    }

    /** Die Hilfe im Jar. */
    public static Help bundled() {
        try (InputStream in = Help.class.getClassLoader().getResourceAsStream(FILE)) {
            if (in == null) return new Help(List.of());
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Themen zu dieser Seite (Route ohne führenden Schrägstrich), in der Reihenfolge der Datei. */
    public List<Topic> forPage(String route) {
        String page = normalize(route);
        return topics.stream().filter(t -> t.pages().contains(page)).toList();
    }

    /** Das erste Thema zur Seite, sonst das erste überhaupt. */
    public Optional<Topic> start(String route) {
        return forPage(route).stream().findFirst().or(() -> topics.stream().findFirst());
    }

    public List<Topic> search(String query) {
        if (query == null || query.isBlank()) return topics;
        return topics.stream().filter(t -> t.matches(query)).toList();
    }

    /** {@code /gallery/x?y} → {@code gallery}; nur der erste Abschnitt zählt. */
    static String normalize(String route) {
        if (route == null) return "";
        String r = route.strip();
        int q = r.indexOf('?');
        if (q >= 0) r = r.substring(0, q);
        while (r.startsWith("/")) r = r.substring(1);
        int slash = r.indexOf('/');
        return slash >= 0 ? r.substring(0, slash) : r;
    }
}
