package consulting.segieth.vfs.ai;

/**
 * Vorlagen für die KI-Einstellungen. Alle sprechen die OpenAI-kompatible
 * Schnittstelle {@code POST <adresse>/chat/completions} mit Bildern als
 * {@code image_url}; Adresse und Modell lassen sich danach frei ändern.
 */
public enum AiProvider {
    MISTRAL("Mistral", "https://api.mistral.ai/v1", "mistral-small-latest", true),
    OPENAI("OpenAI", "https://api.openai.com/v1", "gpt-4.1-mini", true),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1", "mistralai/mistral-small-3.2-24b-instruct", true),
    OLLAMA("Ollama (lokal, ohne Schlüssel)", "http://localhost:11434/v1", "gemma3", false),
    CUSTOM("Andere (OpenAI-kompatibel)", "", "", false);

    private final String label;
    private final String baseUrl;
    private final String model;
    private final boolean needsKey;

    AiProvider(String label, String baseUrl, String model, boolean needsKey) {
        this.label = label;
        this.baseUrl = baseUrl;
        this.model = model;
        this.needsKey = needsKey;
    }

    public String label() { return label; }
    public String baseUrl() { return baseUrl; }
    public String model() { return model; }
    public boolean needsKey() { return needsKey; }
}
