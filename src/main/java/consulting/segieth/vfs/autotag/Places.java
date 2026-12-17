package consulting.segieth.vfs.autotag;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Offline-Ortssuche: GPS-Position zum nächsten Ort mit mindestens 5000
 * Einwohnern, ohne Online-Dienst. Die Ortsliste {@value #RESOURCE} stammt von
 * GeoNames (CC BY 4.0, https://www.geonames.org) und wird mit
 * {@code scripts/orte-aktualisieren.sh} erzeugt: Name, Breite, Länge, Ländercode.
 */
public final class Places {

    private static final Logger log = LoggerFactory.getLogger(Places.class);

    static final String RESOURCE = "/geo/orte.tsv.gz";

    /** Weiter weg liegt kein Ort mehr „bei“ der Aufnahme (offenes Meer, Wüste, Gebirge). */
    static final double MAX_DISTANCE_KM = 25;

    public record Place(String name, String countryCode, double latitude, double longitude) {
        /** Ländername auf Deutsch, z. B. „Griechenland“ für GR. */
        public String country() {
            String name = Locale.of("", countryCode).getDisplayCountry(Locale.GERMAN);
            return name.isBlank() ? countryCode : name;
        }
    }

    private static volatile @Nullable Places bundled;

    /** Zellen von 1° × 1° → Orte darin. */
    private final Map<Long, List<Place>> grid = new HashMap<>();
    private final int size;

    public Places(List<Place> places) {
        for (Place p : places) {
            grid.computeIfAbsent(cell(Math.floor(p.latitude()), Math.floor(p.longitude())), k -> new ArrayList<>()).add(p);
        }
        size = places.size();
    }

    /** Die mitgelieferte Ortsliste; fehlt sie, eine leere (dann gibt es keine Orts-Tags). */
    public static Places bundled() {
        Places p = bundled;
        if (p == null) {
            synchronized (Places.class) {
                p = bundled;
                if (p == null) {
                    p = load();
                    bundled = p;
                }
            }
        }
        return p;
    }

    private static Places load() {
        try (InputStream in = Places.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                log.warn("Ortsliste {} fehlt, Orts-Tags werden übersprungen", RESOURCE);
                return new Places(List.of());
            }
            Places places = parse(new GZIPInputStream(in));
            log.info("Ortsliste geladen: {} Orte", places.size());
            return places;
        } catch (IOException e) {
            log.warn("Ortsliste {} nicht lesbar, Orts-Tags werden übersprungen", RESOURCE, e);
            return new Places(List.of());
        }
    }

    static Places parse(InputStream in) throws IOException {
        List<Place> list = new ArrayList<>();
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        while ((line = reader.readLine()) != null) {
            String[] f = line.split("\t");
            if (f.length < 4) continue;
            try {
                list.add(new Place(f[0], f[3], Double.parseDouble(f[1]), Double.parseDouble(f[2])));
            } catch (NumberFormatException e) {
                // Zeile überspringen
            }
        }
        return new Places(list);
    }

    public int size() {
        return size;
    }

    /** Nächster Ort im Umkreis von {@value #MAX_DISTANCE_KM} km oder {@code null}. */
    public @Nullable Place nearest(double latitude, double longitude) {
        double cellLat = Math.floor(latitude);
        double cellLon = Math.floor(longitude);
        Place best = null;
        double bestKm = MAX_DISTANCE_KM;
        for (int dLat = -1; dLat <= 1; dLat++) {
            for (int dLon = -1; dLon <= 1; dLon++) {
                double lon = cellLon + dLon;
                if (lon < -180) lon += 360;
                if (lon >= 180) lon -= 360;
                List<Place> candidates = grid.get(cell(cellLat + dLat, lon));
                if (candidates == null) continue;
                for (Place p : candidates) {
                    double km = distanceKm(latitude, longitude, p.latitude(), p.longitude());
                    if (km <= bestKm) {
                        bestKm = km;
                        best = p;
                    }
                }
            }
        }
        return best;
    }

    private static long cell(double lat, double lon) {
        return ((long) lat + 90) * 1000 + ((long) lon + 180);
    }

    static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 6371 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
}
