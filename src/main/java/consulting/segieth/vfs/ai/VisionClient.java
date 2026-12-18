package consulting.segieth.vfs.ai;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Fragt ein Sprachmodell mit Bildverständnis über die OpenAI-kompatible
 * Schnittstelle {@code /chat/completions}: Mistral, OpenAI, OpenRouter,
 * Ollama, LM Studio und viele andere sprechen sie.
 */
public class VisionClient {

    /** Fehler beim Aufruf; {@link #kind} sagt, ob sich ein neuer Versuch lohnt. */
    public static final class AiException extends RuntimeException {
        public enum Kind {
            /** Schlüssel fehlt oder ist falsch: abbrechen. */
            AUTH,
            /** Zu viele Anfragen: warten und wiederholen. */
            RATE_LIMIT,
            /** Server hat ein Problem oder ist nicht erreichbar: später wiederholen. */
            TEMPORARY,
            /** Anfrage abgelehnt (Modell unbekannt, kann keine Bilder …): abbrechen. */
            REJECTED
        }

        private final Kind kind;
        private final @Nullable Duration retryAfter;

        AiException(Kind kind, String message, @Nullable Duration retryAfter) {
            super(message);
            this.kind = kind;
            this.retryAfter = retryAfter;
        }

        public Kind kind() { return kind; }
        public Optional<Duration> retryAfter() { return Optional.ofNullable(retryAfter); }
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpClient http;
    private final Duration timeout;

    public VisionClient() {
        this(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build(), Duration.ofSeconds(180));
    }

    VisionClient(HttpClient http, Duration timeout) {
        this.http = http;
        this.timeout = timeout;
    }

    /** Schickt Anweisung, Frage und ein JPEG; liefert den Antworttext des Modells. */
    public String ask(AiConfig config, String system, String question, byte[] jpeg) {
        HttpRequest.Builder request = HttpRequest.newBuilder(endpointUri(config))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body(config, system, question, jpeg)));
        if (config.apiKey() != null && !config.apiKey().isBlank()) {
            request.header("Authorization", "Bearer " + config.apiKey().strip());
        }
        HttpResponse<String> response;
        try {
            response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new AiException(AiException.Kind.TEMPORARY,
                    config.host() + " nicht erreichbar: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()),
                    null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiException(AiException.Kind.TEMPORARY, "Abgebrochen", null);
        }
        return answer(config, response.statusCode(), response.body(),
                response.headers().firstValue("Retry-After").orElse(null));
    }

    private static URI endpointUri(AiConfig config) {
        try {
            URI uri = URI.create(config.endpoint());
            if (uri.getScheme() == null || uri.getHost() == null) throw new IllegalArgumentException();
            return uri;
        } catch (IllegalArgumentException e) {
            throw new AiException(AiException.Kind.REJECTED, "Ungültige Adresse: " + config.baseUrl(), null);
        }
    }

    static String body(AiConfig config, String system, String question, byte[] jpeg) {
        ObjectNode body = JSON.createObjectNode();
        body.put("model", config.model().strip());
        body.put("temperature", 0.2);
        body.put("max_tokens", 400);
        ArrayNode messages = body.putArray("messages");
        messages.addObject().put("role", "system").put("content", system);
        ObjectNode user = messages.addObject();
        user.put("role", "user");
        ArrayNode content = user.putArray("content");
        content.addObject().put("type", "text").put("text", question);
        ObjectNode image = content.addObject();
        image.put("type", "image_url");
        image.putObject("image_url").put("url", "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(jpeg));
        return JSON.writeValueAsString(body);
    }

    /** Wertet Status und Antwort aus. */
    static String answer(AiConfig config, int status, String body, @Nullable String retryAfter) {
        if (status == 401 || status == 403) {
            throw new AiException(AiException.Kind.AUTH,
                    "API-Schlüssel für " + config.host() + " fehlt oder ist ungültig (" + status + ")", null);
        }
        if (status == 429) {
            throw new AiException(AiException.Kind.RATE_LIMIT,
                    "Zu viele Anfragen an " + config.host() + " (429)" + detail(body), parseRetryAfter(retryAfter));
        }
        if (status >= 500) {
            throw new AiException(AiException.Kind.TEMPORARY,
                    config.host() + " meldet einen Fehler (" + status + ")" + detail(body), null);
        }
        if (status < 200 || status >= 300) {
            throw new AiException(AiException.Kind.REJECTED,
                    config.host() + " lehnt die Anfrage ab (" + status + ")" + detail(body), null);
        }
        JsonNode content;
        try {
            content = JSON.readTree(body).path("choices").path(0).path("message").path("content");
        } catch (JacksonException e) {
            throw new AiException(AiException.Kind.REJECTED, config.host() + " liefert keine lesbare Antwort", null);
        }
        if (content.isString()) return content.asString();
        if (content.isArray()) {
            // manche Modelle liefern die Antwort in Teilen: [{"type":"text","text":"…"}, …]
            StringBuilder text = new StringBuilder();
            for (JsonNode part : content) {
                if (part.isString()) text.append(part.asString());
                else if ("text".equals(part.path("type").asString(""))) text.append(part.path("text").asString(""));
            }
            return text.toString();
        }
        throw new AiException(AiException.Kind.REJECTED, config.host() + " liefert keine Antwort", null);
    }

    /** Fehlermeldung des Servers, kurz: {"message": …} oder {"error": {"message": …}}. */
    private static String detail(String body) {
        if (body == null || body.isBlank()) return "";
        String message = null;
        try {
            JsonNode root = JSON.readTree(body);
            JsonNode m = root.path("error").path("message");
            if (!m.isString()) m = root.path("message");
            if (!m.isString()) m = root.path("detail");
            if (!m.isString() && root.path("error").isString()) m = root.path("error");
            if (m.isString()) message = m.asString();
        } catch (JacksonException e) {
            message = body;
        }
        if (message == null || message.isBlank()) return "";
        message = message.strip().replaceAll("\\s+", " ");
        return ": " + (message.length() > 200 ? message.substring(0, 200) + " …" : message);
    }

    static @Nullable Duration parseRetryAfter(@Nullable String value) {
        if (value == null) return null;
        try {
            long seconds = Long.parseLong(value.strip());
            return Duration.ofSeconds(Math.max(1, Math.min(seconds, 120)));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
