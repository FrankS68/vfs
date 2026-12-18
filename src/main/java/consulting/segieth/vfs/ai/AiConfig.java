package consulting.segieth.vfs.ai;

import java.net.URI;

import org.jspecify.annotations.Nullable;

/** Was ein Aufruf braucht: Adresse der Schnittstelle, Modell und (optional) API-Schlüssel. */
public record AiConfig(String baseUrl, String model, @Nullable String apiKey) {

    /** Rechnername der Adresse, für den Hinweis, wohin die Bilder gehen. */
    public String host() {
        try {
            String h = URI.create(baseUrl.strip()).getHost();
            return h == null ? baseUrl : h;
        } catch (IllegalArgumentException e) {
            return baseUrl;
        }
    }

    /** Läuft das Modell auf diesem Rechner (Ollama, LM Studio …)? Dann verlassen die Bilder ihn nicht. */
    public boolean isLocal() {
        String h = host();
        return "localhost".equalsIgnoreCase(h) || h.startsWith("127.") || "[::1]".equals(h) || "::1".equals(h);
    }

    /** {@code https://api.mistral.ai/v1} → {@code https://api.mistral.ai/v1/chat/completions}. */
    public String endpoint() {
        String base = baseUrl.strip();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        return base.endsWith("/chat/completions") ? base : base + "/chat/completions";
    }

    @Override
    public String toString() {
        // nie den Schlüssel in Logs oder Fehlermeldungen
        return "AiConfig[" + baseUrl + ", " + model + (apiKey == null || apiKey.isBlank() ? "" : ", Schlüssel gesetzt") + "]";
    }
}
