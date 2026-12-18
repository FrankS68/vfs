package consulting.segieth.feedback;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spricht mit der REST-Schnittstelle von Vikunja: Projekt prüfen und Aufgabe anlegen.
 * Der Token geht nur in den Authorization-Header, nie in eine Meldung.
 */
@Component
public class VikunjaClient {

    /** Wohin: Adresse (mit oder ohne {@code /api/v1}), Projekt-Nummer und API-Token. */
    public record Target(String baseUrl, long projectId, @Nullable String token) {
        @Override
        public String toString() {
            return "Target[" + baseUrl + ", Projekt " + projectId + "]";
        }
    }

    /** Eine angelegte Aufgabe: Nummer, Kennung wie {@code #12} und Link in die Vikunja-Oberfläche. */
    public record Task(long id, String identifier, String url) {}

    /** Fehler mit einer Meldung für die Oberfläche (ohne Token). */
    public static class VikunjaException extends RuntimeException {
        public VikunjaException(String message) {
            super(message);
        }
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpClient http;
    private final Duration timeout;

    public VikunjaClient() {
        this(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build(), Duration.ofSeconds(30));
    }

    VikunjaClient(HttpClient http, Duration timeout) {
        this.http = http;
        this.timeout = timeout;
    }

    /** Prüft Adresse, Token und Projekt; liefert den Namen des Projekts. */
    public String projectTitle(Target target) {
        JsonNode project = send(target, request(target, "/projects/" + target.projectId()).GET());
        return project.path("title").asString("Projekt " + target.projectId());
    }

    /** Legt im Projekt eine Aufgabe an. {@code description} ist HTML. */
    public Task createTask(Target target, String title, String description) {
        ObjectNode body = JSON.createObjectNode();
        body.put("title", title);
        body.put("description", description);
        JsonNode task = send(target, request(target, "/projects/" + target.projectId() + "/tasks")
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))));
        long id = task.path("id").asLong();
        String identifier = task.path("identifier").asString("");
        if (identifier.isBlank()) identifier = "#" + task.path("index").asLong(id);
        return new Task(id, identifier, webBase(target.baseUrl()) + "/tasks/" + id);
    }

    private HttpRequest.Builder request(Target target, String path) {
        if (target.token() == null || target.token().isBlank()) {
            throw new VikunjaException("Kein API-Token eingetragen.");
        }
        return HttpRequest.newBuilder(uri(target.baseUrl(), path))
                .timeout(timeout)
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + target.token().strip());
    }

    private JsonNode send(Target target, HttpRequest.Builder request) {
        HttpResponse<String> response;
        try {
            response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new VikunjaException(host(target.baseUrl()) + " nicht erreichbar: "
                    + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new VikunjaException("Abgebrochen");
        }
        int status = response.statusCode();
        JsonNode json = parse(response.body());
        if (status >= 200 && status < 300) {
            if (json == null) throw new VikunjaException("Vikunja hat keine gültige Antwort geschickt (HTTP " + status + ").");
            return json;
        }
        String message = json == null ? "" : json.path("message").asString("");
        throw new VikunjaException(switch (status) {
            case 401 -> "Vikunja lehnt den Token ab (ungültig oder abgelaufen).";
            case 403 -> "Der Token darf in Projekt " + target.projectId() + " nichts anlegen"
                    + " (Rechte „Projekte“ und „Aufgaben“ nötig).";
            case 404 -> "Projekt " + target.projectId() + " gibt es nicht, oder die Adresse stimmt nicht.";
            default -> "Vikunja antwortet mit HTTP " + status + (message.isBlank() ? "" : ": " + message);
        });
    }

    private static @Nullable JsonNode parse(@Nullable String body) {
        if (body == null || body.isBlank()) return null;
        try {
            return JSON.readTree(body);
        } catch (JacksonException e) {
            return null;
        }
    }

    /** {@code https://vikunja.fritz.box/} oder {@code …/api/v1} → {@code https://vikunja.fritz.box}. */
    static String webBase(String baseUrl) {
        String b = baseUrl == null ? "" : baseUrl.strip();
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        if (b.endsWith("/api/v1")) b = b.substring(0, b.length() - "/api/v1".length());
        return b;
    }

    static URI uri(String baseUrl, String path) {
        try {
            URI uri = URI.create(webBase(baseUrl) + "/api/v1" + path);
            if (uri.getScheme() == null || uri.getHost() == null
                    || !(uri.getScheme().equals("http") || uri.getScheme().equals("https"))) {
                throw new IllegalArgumentException();
            }
            return uri;
        } catch (IllegalArgumentException e) {
            throw new VikunjaException("Ungültige Adresse: „" + baseUrl + "“ (z. B. https://vikunja.fritz.box)");
        }
    }

    private static String host(String baseUrl) {
        try {
            String h = URI.create(webBase(baseUrl)).getHost();
            return h == null ? baseUrl : h;
        } catch (IllegalArgumentException e) {
            return baseUrl;
        }
    }
}
