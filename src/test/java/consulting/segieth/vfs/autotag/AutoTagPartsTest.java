package consulting.segieth.vfs.autotag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.zip.GZIPInputStream;

import org.junit.jupiter.api.Test;

import consulting.segieth.vfs.autotag.DateHints.YearMonth;
import consulting.segieth.vfs.autotag.Places.Place;

/** Bausteine der automatischen Verschlagwortung, ohne Spring. */
class AutoTagPartsTest {

    static final Place CHANIA = new Place("Chania", "GR", 35.51124, 24.02921);
    static final Place HERAKLION = new Place("Heraklion", "GR", 35.32787, 25.14341);

    static Path fixture(String name) throws URISyntaxException {
        return Path.of(AutoTagPartsTest.class.getResource("/autotag/" + name).toURI());
    }

    @Test
    void datumAusDateiUndOrdnernamen() {
        assertEquals(LocalDate.of(2019, 7, 14), DateHints.dateIn("IMG_20190714_123456.jpg"));
        assertEquals(LocalDate.of(2019, 7, 14), DateHints.dateIn("IMG-20190714-WA0001.jpg"));
        assertEquals(LocalDate.of(2019, 7, 14), DateHints.dateIn("2019-07-14 Geburtstag.jpg"));
        assertNull(DateHints.dateIn("P1020304.JPG"), "Kameranummer ist kein Datum");
        assertNull(DateHints.dateIn("IMG_20190231.jpg"), "31. Februar gibt es nicht");
        assertNull(DateHints.dateIn("DSC_1234.jpg"));

        assertEquals(new YearMonth(2019, 7), DateHints.yearMonthIn("2019-07 Kreta"));
        assertEquals(new YearMonth(2019, null), DateHints.yearMonthIn("Kreta 2019"));
        assertNull(DateHints.yearMonthIn("Kreta"));
        assertNull(DateHints.yearMonthIn("100CANON"));
    }

    @Test
    void ordnernamenWerdenSchlagworte() {
        assertEquals("Kreta", FolderWords.clean("2019-07 Kreta"));
        assertEquals("Geburtstag Oma", FolderWords.clean("2019-07-14_Geburtstag_Oma"));
        assertEquals("Kreta", FolderWords.clean("Kreta 2019"));
        assertNull(FolderWords.clean("DCIM"));
        assertNull(FolderWords.clean("100CANON"));
        assertNull(FolderWords.clean("101_FUJI"));
        assertNull(FolderWords.clean("Neuer Ordner"));
        assertNull(FolderWords.clean("2019"));

        assertEquals(List.of("2019-07 Kreta", "DCIM", "Strand"),
                FolderWords.foldersBetween("D:\\Fotos", "D:\\Fotos\\2019-07 Kreta\\DCIM\\Strand\\IMG_1.jpg"));
        assertEquals(List.of("Fotos"), FolderWords.foldersBetween("D:\\", "D:\\Fotos\\IMG_1.jpg"));
        assertEquals(List.of("Urlaub"), FolderWords.foldersBetween("/home/frank/Bilder/", "/home/frank/Bilder/Urlaub/a.jpg"));
        assertEquals(List.of(), FolderWords.foldersBetween("D:\\Fotos", "D:\\Fotos2\\a.jpg"));
        assertEquals(List.of("Kreta", "Strand"),
                FolderWords.between("D:\\Fotos", "D:\\Fotos\\2019-07 Kreta\\DCIM\\Strand\\IMG_1.jpg"));
    }

    @Test
    void metadatenAusBild() throws Exception {
        MediaFacts facts = MetadataReader.read(fixture("kreta.jpg"));
        assertEquals(LocalDate.of(2019, 7, 14), facts.date());
        assertEquals("Canon EOS 80D", facts.camera());
        assertEquals(35.5138, facts.latitude(), 0.001);
        assertEquals(24.0180, facts.longitude(), 0.001);
        assertEquals(List.of("Strand", "Sonnenuntergang"), facts.keywords());

        MediaFacts nothing = MetadataReader.read(fixture("ohne-exif.jpg"));
        assertNull(nothing.date());
        assertNull(nothing.camera());
        assertTrue(nothing.keywords().isEmpty());
    }

    @Test
    void metadatenAusVideoUndMusik() throws Exception {
        assertEquals(LocalDate.of(2021, 8, 3), MetadataReader.read(fixture("clip.mp4")).date());

        MediaFacts song = MetadataReader.read(fixture("lied.mp3"));
        assertEquals("Die Ärzte", song.artist());
        assertEquals("Die Bestie in Menschengestalt", song.album());
        assertEquals("Punk", song.genre());
        assertNull(song.date());
    }

    @Test
    void kaputteDateiLiefertNurDatumAusDemNamen(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        Path broken = java.nio.file.Files.write(dir.resolve("IMG_20200102_101010.jpg"), new byte[] {1, 2, 3});
        MediaFacts facts = MetadataReader.read(broken);
        assertEquals(LocalDate.of(2020, 1, 2), facts.date());
        assertNull(facts.camera());
    }

    @Test
    void kameraName() {
        assertEquals("Canon EOS 80D", MetadataReader.camera("Canon", "Canon EOS 80D"));
        assertEquals("Apple iPhone 12", MetadataReader.camera("Apple", "iPhone 12"));
        assertEquals("NIKON D750", MetadataReader.camera("NIKON CORPORATION", "NIKON D750"));
        assertEquals("SAMSUNG", MetadataReader.camera("SAMSUNG", " "));
        assertNull(MetadataReader.camera(null, null));
        assertEquals("Rock", MetadataReader.genre("(17)Rock"));
        assertNull(MetadataReader.genre("(17)"));
        assertEquals(35.5138, MetadataReader.parseIso6709("+35.5138+024.0180+012.000/")[0], 1e-9);
        assertNull(MetadataReader.parseIso6709("+00.0000+000.0000/"));
    }

    @Test
    void naechsterOrtImUmkreis() throws Exception {
        Places places = new Places(List.of(CHANIA, HERAKLION));
        assertEquals("Chania", places.nearest(35.5138, 24.0180).name());
        assertEquals("Heraklion", places.nearest(35.30, 25.10).name());
        assertNull(places.nearest(34.0, 20.0), "mitten im Meer ist kein Ort in der Nähe");
        assertEquals("Griechenland", CHANIA.country());

        // Ortsdatei: Name, Breite, Länge, Land; Zellgrenzen bei negativen Koordinaten
        String tsv = "Rio de Janeiro\t-22.90642\t-43.18223\tBR\nkaputt\tx\ty\tZZ\n";
        Places parsed = Places.parse(new ByteArrayInputStream(tsv.getBytes(StandardCharsets.UTF_8)));
        assertEquals(1, parsed.size());
        assertEquals("Rio de Janeiro", parsed.nearest(-22.99, -43.01).name());
        assertEquals("Brasilien", parsed.nearest(-22.99, -43.01).country());
    }

    @Test
    void mitgelieferteOrtslisteIstLesbar() throws Exception {
        var in = Places.class.getResourceAsStream(Places.RESOURCE);
        assertNotNull(in, "Ortsliste " + Places.RESOURCE + " fehlt");
        Places bundled = Places.parse(new GZIPInputStream(in));
        assertTrue(bundled.size() > 10_000, "nur " + bundled.size() + " Orte");
        assertEquals("Griechenland", bundled.nearest(35.5138, 24.0180).country());
        assertEquals("Deutschland", bundled.nearest(48.137, 11.575).country());
    }

    @Test
    void tagPfade() {
        MediaFacts facts = new MediaFacts(LocalDate.of(2019, 7, 14), 35.5, 24.0, "Canon EOS 80D",
                List.of("Strand", "a/b"), null, null, null);
        List<List<String>> paths = TagPaths.of(facts, List.of("2019-07 Kreta", "DCIM"), CHANIA);
        assertEquals(List.of(
                List.of("Datum", "2019", "07 Juli"),
                List.of("Ort", "Griechenland", "Chania"),
                List.of("Kamera", "Canon EOS 80D"),
                List.of("Ordner", "Kreta"),
                List.of("Stichwort", "Strand"),
                List.of("Stichwort", "a-b")), paths);

        // ohne Aufnahmedatum: Datum aus dem Ordnernamen, notfalls nur das Jahr
        assertEquals(List.of(List.of("Datum", "2018"), List.of("Ordner", "Sylt")),
                TagPaths.of(MediaFacts.NONE, List.of("Sylt 2018"), null));

        MediaFacts song = new MediaFacts(null, null, null, null, List.of(), "Die Ärzte", "Le Frisur", "Punk");
        assertEquals(List.of(
                List.of("Musik", "Interpret", "Die Ärzte"),
                List.of("Musik", "Album", "Le Frisur"),
                List.of("Musik", "Genre", "Punk")), TagPaths.of(song, List.of(), null));
    }
}
