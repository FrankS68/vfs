package consulting.segieth.base.ui;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vaadin.flow.server.streams.DownloadHandler;
import com.vaadin.flow.server.streams.DownloadResponse;

/**
 * Profilbilder der Login-Anbieter (Google, GitHub …), von VFS selbst geholt und
 * zwischengespeichert. Lädt der Browser sie direkt von einer localhost-Seite,
 * antwortet Google oft mit 403; dann zeigte die Kopfzeile ein kaputtes Bild.
 * Klappt es auch so nicht, bekommt der Browser 404 und der Avatar zeigt Initialen.
 */
final class AvatarImages {

    private static final Logger log = LoggerFactory.getLogger(AvatarImages.class);

    /** Höchstens so groß (Bytes); Profilbilder sind wenige KB. */
    static final int MAX_BYTES = 512 * 1024;

    record Picture(byte[] bytes, String contentType) {}

    private static final Map<String, Picture> CACHE = new ConcurrentHashMap<>();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private AvatarImages() {}

    static DownloadHandler handler(String url) {
        return DownloadHandler.fromInputStream(event -> {
            Picture p = CACHE.get(url);
            if (p == null) {
                // Fehlschläge nicht merken: beim nächsten Seitenaufbau neuer Versuch
                p = fetch(url).orElse(null);
                if (p == null) return DownloadResponse.error(404);
                CACHE.put(url, p);
            }
            return new DownloadResponse(new ByteArrayInputStream(p.bytes()), "avatar", p.contentType(), p.bytes().length);
        }).inline();
    }

    static Optional<Picture> fetch(String url) {
        try {
            URI uri = URI.create(url);
            if (!"https".equalsIgnoreCase(uri.getScheme())) return Optional.empty();
            HttpResponse<byte[]> response = HTTP.send(HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(10))
                    .header("Accept", "image/*")
                    .GET().build(), HttpResponse.BodyHandlers.ofByteArray());
            String type = response.headers().firstValue("Content-Type").orElse("");
            if (response.statusCode() != 200 || !type.startsWith("image/") || response.body().length > MAX_BYTES) {
                log.info("Profilbild nicht geladen ({}, {})", response.statusCode(), type);
                return Optional.empty();
            }
            return Optional.of(new Picture(response.body(), type));
        } catch (Exception e) {
            log.info("Profilbild nicht geladen: {}", e.toString());
            return Optional.empty();
        }
    }
}
