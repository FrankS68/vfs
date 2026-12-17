package consulting.segieth.vfs.autotag;

import java.time.LocalDate;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * Was die Metadaten einer Datei über sie verraten: Aufnahmedatum, GPS-Position,
 * Kamera, eingebettete Stichwörter und bei Musik Interpret, Album und Genre.
 * Jedes Feld kann fehlen.
 */
public record MediaFacts(
        @Nullable LocalDate date,
        @Nullable Double latitude,
        @Nullable Double longitude,
        @Nullable String camera,
        List<String> keywords,
        @Nullable String artist,
        @Nullable String album,
        @Nullable String genre) {

    public static final MediaFacts NONE = new MediaFacts(null, null, null, null, List.of(), null, null, null);

    public boolean hasPosition() {
        return latitude != null && longitude != null;
    }

    public MediaFacts withDate(@Nullable LocalDate newDate) {
        return new MediaFacts(newDate, latitude, longitude, camera, keywords, artist, album, genre);
    }
}
