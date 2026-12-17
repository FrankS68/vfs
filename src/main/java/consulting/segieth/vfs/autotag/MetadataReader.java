package consulting.segieth.vfs.autotag;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.tag.FieldKey;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.drew.imaging.ImageMetadataReader;
import com.drew.lang.GeoLocation;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifDirectoryBase;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.exif.GpsDirectory;
import com.drew.metadata.iptc.IptcDirectory;
import com.drew.metadata.mov.QuickTimeDirectory;
import com.drew.metadata.mov.metadata.QuickTimeMetadataDirectory;
import com.drew.metadata.mp4.Mp4Directory;
import com.drew.metadata.xmp.XmpDirectory;

import consulting.segieth.vfs.domain.MediaKind;

/**
 * Liest die Metadaten einer Datei: EXIF, GPS, IPTC und XMP aus Bildern,
 * Aufnahmezeit und Ort aus mp4/mov-Videos, ID3 & Co. aus Musik. Liest nur die
 * Kopfdaten, nicht die ganze Datei. Was fehlt oder kaputt ist, bleibt leer.
 */
public final class MetadataReader {

    private static final Logger log = LoggerFactory.getLogger(MetadataReader.class);

    /** ISO 6709 wie in iPhone-Videos: {@code +35.5138+024.0180+012.000/}. */
    private static final Pattern ISO6709 = Pattern.compile("([+-]\\d+(?:\\.\\d+)?)([+-]\\d+(?:\\.\\d+)?)");

    /**
     * jaudiotagger schreibt sonst für jede Datei mehrere INFO-Zeilen ins Log. Mit Spring regelt das
     * {@code logging.level.org.jaudiotagger}; das hier gilt auch ohne (Tests). Fest gehalten, weil
     * java.util.logging Logger sonst verwirft und die Einstellung verloren geht.
     */
    private static final java.util.logging.Logger JAUDIOTAGGER = java.util.logging.Logger.getLogger("org.jaudiotagger");

    static {
        JAUDIOTAGGER.setLevel(Level.WARNING);
    }

    private MetadataReader() {}

    public static MediaFacts read(Path file) {
        MediaFacts facts;
        try {
            facts = MediaKind.ofFileName(file.toString()) == MediaKind.AUDIO
                    ? readAudio(file)
                    : readImageOrVideo(file);
        } catch (Exception | LinkageError e) {
            log.debug("Keine Metadaten aus {}: {}", file, e.toString());
            facts = MediaFacts.NONE;
        }
        if (facts.date() == null) {
            // IMG_20190714_123456.jpg, WhatsApp, Screenshots …
            facts = facts.withDate(DateHints.dateIn(file.getFileName().toString()));
        }
        return facts;
    }

    private static MediaFacts readImageOrVideo(Path file) throws Exception {
        Metadata metadata = ImageMetadataReader.readMetadata(file.toFile());
        LocalDate date = null;
        Double lat = null;
        Double lon = null;
        String make = null;
        String model = null;
        List<String> keywords = new ArrayList<>();

        for (Directory dir : metadata.getDirectories()) {
            if (dir instanceof ExifSubIFDDirectory exif && date == null) {
                date = wallClockDate(exif.getDate(ExifDirectoryBase.TAG_DATETIME_ORIGINAL, utc()));
                if (date == null) date = wallClockDate(exif.getDate(ExifDirectoryBase.TAG_DATETIME_DIGITIZED, utc()));
            } else if (dir instanceof ExifIFD0Directory ifd0) {
                make = firstNonBlank(make, ifd0.getString(ExifDirectoryBase.TAG_MAKE));
                model = firstNonBlank(model, ifd0.getString(ExifDirectoryBase.TAG_MODEL));
                if (date == null) date = wallClockDate(ifd0.getDate(ExifDirectoryBase.TAG_DATETIME, utc()));
                // Windows-Explorer: Eigenschaften → Markierungen
                addSplit(keywords, ifd0.getDescription(ExifDirectoryBase.TAG_WIN_KEYWORDS));
            } else if (dir instanceof GpsDirectory gps && lat == null) {
                GeoLocation geo = gps.getGeoLocation();
                if (geo != null && !geo.isZero()) {
                    lat = geo.getLatitude();
                    lon = geo.getLongitude();
                }
            } else if (dir instanceof IptcDirectory iptc) {
                List<String> iptcKeywords = iptc.getKeywords();
                if (iptcKeywords != null) iptcKeywords.forEach(k -> addKeyword(keywords, k));
            } else if (dir instanceof XmpDirectory xmp) {
                for (Map.Entry<String, String> e : xmp.getXmpProperties().entrySet()) {
                    if (e.getKey().startsWith("dc:subject[")) addKeyword(keywords, e.getValue());
                }
            } else if (dir instanceof QuickTimeMetadataDirectory qtMeta) {
                if (date == null) date = localDate(qtMeta.getDate(QuickTimeMetadataDirectory.TAG_CREATION_DATE));
                make = firstNonBlank(make, qtMeta.getString(QuickTimeMetadataDirectory.TAG_MAKE));
                model = firstNonBlank(model, qtMeta.getString(QuickTimeMetadataDirectory.TAG_MODEL));
                addSplit(keywords, qtMeta.getString(QuickTimeMetadataDirectory.TAG_KEYWORDS));
                if (lat == null) {
                    double[] pos = parseIso6709(qtMeta.getString(QuickTimeMetadataDirectory.TAG_LOCATION_ISO6709));
                    if (pos != null) { lat = pos[0]; lon = pos[1]; }
                }
            } else if (dir instanceof QuickTimeDirectory qt && date == null) {
                date = localDate(qt.getDate(QuickTimeDirectory.TAG_CREATION_TIME));
            } else if (dir instanceof Mp4Directory mp4 && date == null) {
                date = localDate(mp4.getDate(Mp4Directory.TAG_CREATION_TIME));
            }
        }
        if (!DateHints.plausible(date)) date = null;
        return new MediaFacts(date, lat, lon, camera(make, model), List.copyOf(keywords), null, null, null);
    }

    private static MediaFacts readAudio(Path file) throws Exception {
        AudioFile audio = AudioFileIO.read(file.toFile());
        org.jaudiotagger.tag.Tag tag = audio.getTag();
        if (tag == null) return MediaFacts.NONE;
        String artist = firstNonBlank(blankToNull(tag.getFirst(FieldKey.ALBUM_ARTIST)), tag.getFirst(FieldKey.ARTIST));
        // Bei Samplern ist „Various Artists“ kein sinnvoller Interpret
        if (artist != null && artist.toLowerCase(Locale.ROOT).startsWith("various")) {
            artist = blankToNull(tag.getFirst(FieldKey.ARTIST));
        }
        return new MediaFacts(null, null, null, null, List.of(),
                blankToNull(artist), blankToNull(tag.getFirst(FieldKey.ALBUM)), genre(tag.getFirst(FieldKey.GENRE)));
    }

    /**
     * Kamera aus Hersteller und Modell: „Canon“ + „Canon EOS 80D“ wird „Canon EOS 80D“,
     * „Apple“ + „iPhone 12“ wird „Apple iPhone 12“, „NIKON CORPORATION“ + „NIKON D750“ wird „NIKON D750“.
     */
    static @Nullable String camera(@Nullable String make, @Nullable String model) {
        String mk = blankToNull(make);
        String md = blankToNull(model);
        if (md == null) return mk;
        if (mk == null) return md;
        String brand = mk.split("[\\s,]+")[0];
        if (md.toLowerCase(Locale.ROOT).startsWith(brand.toLowerCase(Locale.ROOT))) return md;
        return brand + " " + md;
    }

    /** ID3v1-Genres stehen manchmal als „(17)“ oder „(17)Rock“ drin. */
    static @Nullable String genre(@Nullable String raw) {
        String g = blankToNull(raw);
        if (g == null) return null;
        g = g.replaceAll("^\\(\\d+\\)", "").strip();
        return g.isEmpty() || g.chars().allMatch(Character::isDigit) ? null : g;
    }

    static double @Nullable [] parseIso6709(@Nullable String value) {
        if (value == null) return null;
        Matcher m = ISO6709.matcher(value);
        if (!m.find()) return null;
        double lat = Double.parseDouble(m.group(1));
        double lon = Double.parseDouble(m.group(2));
        if (Math.abs(lat) > 90 || Math.abs(lon) > 180 || (lat == 0 && lon == 0)) return null;
        return new double[] {lat, lon};
    }

    private static void addSplit(List<String> keywords, @Nullable String value) {
        if (value == null) return;
        for (String part : value.split("[;,]")) addKeyword(keywords, part);
    }

    private static void addKeyword(List<String> keywords, @Nullable String keyword) {
        String k = blankToNull(keyword);
        if (k != null && k.length() <= 80 && !keywords.contains(k)) keywords.add(k);
    }

    private static TimeZone utc() {
        return TimeZone.getTimeZone(ZoneOffset.UTC);
    }

    /** EXIF-Zeiten haben keine Zeitzone; als UTC gelesen und zurückgerechnet bleibt die Uhrzeit der Kamera. */
    private static @Nullable LocalDate wallClockDate(@Nullable Date date) {
        return date == null ? null : LocalDate.ofInstant(date.toInstant(), ZoneOffset.UTC);
    }

    /** Video-Zeiten sind echte UTC-Zeitpunkte. */
    private static @Nullable LocalDate localDate(@Nullable Date date) {
        return date == null ? null : LocalDate.ofInstant(date.toInstant(), ZoneId.systemDefault());
    }

    private static @Nullable String firstNonBlank(@Nullable String current, @Nullable String candidate) {
        return current != null ? current : blankToNull(candidate);
    }

    private static @Nullable String blankToNull(@Nullable String s) {
        if (s == null) return null;
        String t = s.replace('\u0000', ' ').strip();
        return t.isEmpty() ? null : t;
    }
}
