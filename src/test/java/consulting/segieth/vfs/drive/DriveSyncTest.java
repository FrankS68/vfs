package consulting.segieth.vfs.drive;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import consulting.segieth.vfs.drive.DriveInfoFile.Entry;
import consulting.segieth.vfs.drive.DriveInfoFile.Journal;

/** Wer liest wessen Änderungen ab wo, und was darf weg – ohne Datenbank. */
class DriveSyncTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 18, 17, 0);

    @TempDir Path root;

    @Test
    void eintraegeHinUndZurueck() {
        Entry e = new Entry("2024/Fotos|Sylt/IMG\\1.jpg", "bewertung/google_1", false, NOW, List.of("KEEP", "Frank|S"));
        Entry back = DriveInfoFile.decode(DriveInfoFile.encode(e));
        assertEquals(e, back);
        Entry gone = new Entry(".", "sperre", true, NOW, List.of());
        assertEquals(gone, DriveInfoFile.decode(DriveInfoFile.encode(gone)));
        assertNull(DriveInfoFile.decode("a.jpg|unbekannt|=|2026-01-01T00:00"));
        assertEquals("Sylt", DriveInfoFile.parent("Sylt/a.jpg"));
        assertEquals(".", DriveInfoFile.parent("a.jpg"));
        assertEquals("Sylt/a.jpg", DriveInfoFile.rel(root, root.resolve("Sylt").resolve("a.jpg")));
        assertEquals(".", DriveInfoFile.rel(root, root));
        assertEquals(root.resolve("Sylt").resolve("a.jpg"), DriveInfoFile.resolve(root, "Sylt/a.jpg"));
    }

    @Test
    void alleinBleibtDieDateiLeer() {
        Journal me = journal("a");
        me.append(entry("x.jpg"));
        me.append(entry("y.jpg"));
        DriveSync.prune(me, List.of(), NOW);
        assertTrue(me.entries().isEmpty());
        assertEquals(2, me.deletedUpTo());
        assertEquals(3, me.next());
    }

    @Test
    void neuerRechnerBekommtDenVollstaendigenStand() {
        Journal a = journal("a");
        a.append(entry("alt.jpg"));
        DriveSync.prune(a, List.of(), NOW); // war allein: schon gelöscht
        Journal b = journal("b");

        assertTrue(DriveSync.needsFull(a, b), "b kennt a noch nicht");
        assertTrue(DriveSync.readFrom(b, a).isEmpty(), "b wartet auf den vollständigen Stand");

        long start = a.append(new Entry("alt.jpg", "tags/u", true, NOW, List.of("Urlaub")));
        a.full().put("b", start);
        assertFalse(DriveSync.needsFull(a, b), "nur einmal");
        assertEquals(start, DriveSync.readFrom(b, a).getAsLong());

        // b hat gelesen: a darf löschen
        b.read().put("a", start);
        DriveSync.prune(a, List.of(b), NOW);
        assertTrue(a.entries().isEmpty());
        assertTrue(a.full().isEmpty());
        assertEquals(start + 1, DriveSync.readFrom(b, a).getAsLong());
        assertFalse(DriveSync.needsFull(a, b));
    }

    @Test
    void geloeschtWirdErstWasAlleGelesenHaben() {
        Journal a = journal("a");
        Journal b = journal("b");
        Journal c = journal("c");
        b.read().put("a", 0L);
        c.read().put("a", 0L);
        a.append(entry("1.jpg"));
        a.append(entry("2.jpg"));
        b.read().put("a", 2L);
        c.read().put("a", 1L);
        DriveSync.prune(a, List.of(b, c), NOW);
        assertEquals(List.of(2L), List.copyOf(a.entries().keySet()));

        // c war zu lange weg: hält nicht mehr auf, braucht danach aber den vollständigen Stand
        c.active = NOW.minusDays(40);
        DriveSync.prune(a, List.of(b, c), NOW);
        assertTrue(a.entries().isEmpty());
        assertTrue(DriveSync.needsFull(a, c));
    }

    @Test
    void dateiSchreibenUndLesen() throws Exception {
        Journal a = journal("a");
        a.name = "spiekeroog";
        a.read().put("b", 7L);
        long seq = a.append(new Entry("Sylt/ä.jpg", "tags/u", false, NOW, List.of("Urlaub/Sylt", "+Familie")));
        DriveInfoFile.write(root, a);
        Journal back = DriveInfoFile.read(DriveInfoFile.file(root, "a"), "a");
        assertTrue(back.sameAs(a));
        assertEquals("spiekeroog", back.name());
        assertEquals(List.of("Urlaub/Sylt", "+Familie"), DriveInfoFile.decode(back.entries().get(seq)).data());
    }

    private static Journal journal(String id) {
        Journal j = new Journal(id);
        j.active = NOW;
        return j;
    }

    private static Entry entry(String rel) {
        return new Entry(rel, "gesicht", false, NOW, List.of("nein", "0.1"));
    }
}
