package consulting.segieth.help;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import consulting.segieth.help.Help.Topic;

/** „Wie geht das?“: Themen aus help/hilfe.md, passend zur Seite. */
class HelpTest {

    static final String MD = """
            # Hilfe
            <!--
            ## kein Thema
            -->

            ## Tree
            Seiten: "", gallery

            Text **fett**.

            ## Duplikate
            Seiten: duplicates
            Hashes berechnen.
            Seiten: nicht hier

            ## Ohne Seite
            Nur Text.
            """;

    @Test
    void themenUndSeiten() {
        Help help = Help.parse(MD);
        assertEquals(List.of("Tree", "Duplikate", "Ohne Seite"), help.topics().stream().map(Topic::title).toList());
        Topic tree = help.topics().get(0);
        assertEquals(Set.of("", "gallery"), tree.pages());
        assertEquals("Text **fett**.", tree.body());
        assertEquals("Hashes berechnen.\nSeiten: nicht hier", help.topics().get(1).body());
        assertEquals(Set.of(), help.topics().get(2).pages());
    }

    @Test
    void startJeSeite() {
        Help help = Help.parse(MD);
        assertEquals("Tree", help.start("").orElseThrow().title());
        assertEquals("Tree", help.start("/gallery?folder=x").orElseThrow().title());
        assertEquals("Duplikate", help.start("duplicates").orElseThrow().title());
        assertEquals("Tree", help.start("unbekannt").orElseThrow().title(), "sonst das erste Thema");
        assertTrue(help.forPage("unbekannt").isEmpty());
        assertEquals("gallery", Help.normalize("/gallery/123?x=1"));
    }

    @Test
    void suche() {
        Help help = Help.parse(MD);
        assertEquals(List.of("Duplikate"), help.search("hashes DUPLIKATE").stream().map(Topic::title).toList());
        assertTrue(help.search("gibtsnicht").isEmpty());
        assertEquals(3, help.search(" ").size());
    }

    /** Die mitgelieferte Hilfe: jede Seite des Menüs hat ein Thema. */
    @Test
    void mitgelieferteHilfe() {
        Help help = Help.bundled();
        assertTrue(help.topics().size() >= 10);
        for (String page : List.of("", "gallery", "triage", "duplicates", "imagelist", "filesystem-list",
                "ki-vorschlaege", "ki-einstellungen", "wuensche", "admin", "updates", "aenderungen")) {
            assertFalse(help.forPage(page).isEmpty(), "Thema für Seite „" + page + "“");
        }
        assertFalse(help.search("Tasten 1–9").isEmpty());
        help.topics().forEach(t -> assertFalse(t.body().isBlank(), t.title()));
    }

    @Test
    void dialogZeigtThemaZurSeite() {
        HelpDialog dialog = new HelpDialog(Help.parse(MD), "duplicates");
        assertEquals("Duplikate", dialog.shown().title());
    }
}
