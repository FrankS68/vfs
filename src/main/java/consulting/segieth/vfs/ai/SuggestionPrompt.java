package consulting.segieth.vfs.ai;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Was die KI gefragt wird und wie ihre Antwort zu Tag-Pfaden wird.
 * Sie soll vorhandene Tags bevorzugen, damit kein zweites Vokabular entsteht.
 */
public final class SuggestionPrompt {

    /** Wurzeln, die die automatische Verschlagwortung (Stufe 1) aus Metadaten füllt: kein Fall für die KI. */
    static final Set<String> FACT_ROOTS = Set.of("datum", "ort", "kamera", "ordner", "musik");

    /** Unter diese Wurzel kommen neue Tags der KI, wenn sie keinen Pfad nennt. */
    public static final String NEW_ROOT = "Motiv";

    /** Höchstens so viele vorhandene Tags gehen mit (sonst wird die Anfrage lang und teuer). */
    static final int MAX_VOCABULARY = 300;

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private SuggestionPrompt() {}

    public static String system() {
        return "Du verschlagwortest private Fotos für eine Bildersammlung. "
                + "Antworte ausschließlich mit JSON der Form {\"tags\": [\"…\", \"…\"]}, ohne weiteren Text.";
    }

    /** Die Frage zum Bild, mit dem vorhandenen Vokabular. */
    public static String question(List<String> vocabulary, int max) {
        StringBuilder q = new StringBuilder();
        q.append("Schlage bis zu ").append(max).append(" Schlagwörter für dieses Bild vor.\n")
         .append("Regeln:\n")
         .append("- Passt ein vorhandenes Schlagwort aus der Liste unten, nimm es wörtlich mit seinem Pfad.\n")
         .append("- Nur wenn nichts Vorhandenes passt: neue, kurze deutsche Schlagwörter unter \"")
         .append(NEW_ROOT).append("/\", z. B. ").append(NEW_ROOT).append("/Strand, ")
         .append(NEW_ROOT).append("/Hund, ").append(NEW_ROOT).append("/Geburtstag.\n")
         .append("- Nur was eindeutig zu sehen ist. Kein Datum, kein Ort, keine Kamera, keine Namen von Personen.\n")
         .append("- Lieber wenige treffende als viele vage Schlagwörter.\n");
        List<String> shown = vocabulary.size() > MAX_VOCABULARY ? vocabulary.subList(0, MAX_VOCABULARY) : vocabulary;
        if (shown.isEmpty()) {
            q.append("Es gibt noch keine Schlagwörter.\n");
        } else {
            q.append("Vorhandene Schlagwörter:\n");
            shown.forEach(v -> q.append("- ").append(v).append('\n'));
        }
        return q.toString();
    }

    /** Vokabular für die Frage: alle sichtbaren Tag-Pfade ohne die Metadaten-Zweige, sortiert. */
    public static List<String> vocabulary(Collection<String> tagPaths) {
        return tagPaths.stream()
                .filter(p -> !isFact(p))
                .distinct()
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();
    }

    /**
     * Antwort → Tag-Pfade: vorhandene in ihrer Schreibweise, neue unter {@link #NEW_ROOT};
     * ohne Doppelte und ohne Metadaten-Zweige, höchstens {@code max}.
     */
    public static List<String> parse(String answer, Collection<String> vocabulary, int max) {
        Set<String> result = new LinkedHashSet<>();
        for (String raw : rawTags(answer)) {
            String path = clean(raw);
            if (path.isEmpty()) continue;
            String known = match(path, vocabulary);
            if (known == null && !path.contains("/")) path = NEW_ROOT + "/" + capitalize(path);
            String chosen = known != null ? known : path;
            if (!isFact(chosen)) result.add(chosen);
            if (result.size() >= max) break;
        }
        return new ArrayList<>(result);
    }

    /** Die Liste aus {"tags": […]} (oder einer nackten Liste), auch in ```json … ``` eingepackt. */
    static List<String> rawTags(String answer) {
        if (answer == null) return List.of();
        String text = answer.strip();
        JsonNode node = null;
        int obj = text.indexOf('{'), arr = text.indexOf('[');
        try {
            int objEnd = text.lastIndexOf('}'), arrEnd = text.lastIndexOf(']');
            if (obj >= 0 && (arr < 0 || obj < arr) && objEnd > obj) {
                node = JSON.readTree(text.substring(obj, objEnd + 1));
                JsonNode tags = node == null ? null : node.path("tags");
                if (tags != null && !tags.isArray()) tags = node.path("schlagwörter");
                if (tags != null && !tags.isArray()) tags = node.path("schlagwoerter");
                node = tags;
            } else if (arr >= 0 && arrEnd > arr) {
                node = JSON.readTree(text.substring(arr, arrEnd + 1));
            }
        } catch (JacksonException e) {
            node = null;
        }
        List<String> tags = new ArrayList<>();
        if (node != null && node.isArray()) {
            for (JsonNode t : node) if (t.isString()) tags.add(t.asString());
        }
        return tags;
    }

    /** „ motiv / Strand “ → „motiv/Strand“; Backslash trennt wie Schrägstrich, Teile höchstens 60 Zeichen. */
    static String clean(String raw) {
        List<String> parts = new ArrayList<>();
        for (String part : raw.split("[/\\\\]")) {
            String p = part.strip().replaceAll("\\s+", " ").replaceAll("^[#\"'„“]+|[\"'„“.]+$", "");
            if (p.length() > 60) p = p.substring(0, 60).strip();
            if (!p.isEmpty()) parts.add(p);
        }
        return String.join("/", parts);
    }

    /**
     * Vorhandener Pfad zur Antwort: genau gleich (ohne Groß/klein), sonst ein Pfad,
     * dessen letzter Teil dem einzelnen Wort entspricht („Strand“ → „Motiv/Strand“).
     */
    static @org.jspecify.annotations.Nullable String match(String path, Collection<String> vocabulary) {
        for (String v : vocabulary) if (v.equalsIgnoreCase(path)) return v;
        if (path.contains("/")) return null;
        String found = null;
        for (String v : vocabulary) {
            String last = v.substring(v.lastIndexOf('/') + 1);
            // bei mehreren der kürzeste Pfad
            if (last.equalsIgnoreCase(path) && (found == null || v.length() < found.length())) found = v;
        }
        return found;
    }

    static boolean isFact(String path) {
        int slash = path.indexOf('/');
        String root = (slash < 0 ? path : path.substring(0, slash)).toLowerCase(Locale.ROOT);
        return FACT_ROOTS.contains(root);
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Locale.GERMAN) + s.substring(1);
    }
}
