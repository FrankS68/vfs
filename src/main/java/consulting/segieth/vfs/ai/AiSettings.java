package consulting.segieth.vfs.ai;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * KI-Einstellungen eines Benutzers („bring your own API“): jeder trägt seinen
 * eigenen Anbieter und Schlüssel ein. Der Schlüssel liegt nur in der lokalen
 * Datenbank und wird in der Oberfläche nie wieder angezeigt.
 */
@Entity
@Table(name = "ai_settings")
public class AiSettings {

    @Id
    @GeneratedValue(strategy = GenerationType.AUTO)
    private Long id;

    @Column(name = "user_id", nullable = false, unique = true)
    private String userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AiProvider provider = AiProvider.MISTRAL;

    @Column(name = "base_url", nullable = false, length = 500)
    private String baseUrl = AiProvider.MISTRAL.baseUrl();

    @Column(nullable = false, length = 200)
    private String model = AiProvider.MISTRAL.model();

    @Column(name = "api_key", length = 500)
    private String apiKey;

    @Column(name = "max_tags", nullable = false)
    private int maxTags = 5;

    /** Bilder, auf denen die lokale Erkennung ein Gesicht findet, nicht senden. Vorgabe: an. */
    @Column(name = "protect_faces", nullable = false, columnDefinition = "boolean default true not null")
    private boolean protectFaces = true;

    protected AiSettings() {}

    public AiSettings(String userId) {
        this.userId = userId;
    }

    public Long getId() { return id; }
    public String getUserId() { return userId; }
    public AiProvider getProvider() { return provider; }
    public void setProvider(AiProvider provider) { this.provider = provider; }
    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }
    public boolean hasApiKey() { return apiKey != null && !apiKey.isBlank(); }
    public void setApiKey(String apiKey) { this.apiKey = apiKey; }
    public int getMaxTags() { return maxTags; }
    public void setMaxTags(int maxTags) { this.maxTags = maxTags; }
    public boolean isProtectFaces() { return protectFaces; }
    public void setProtectFaces(boolean protectFaces) { this.protectFaces = protectFaces; }

    public AiConfig toConfig() {
        return new AiConfig(baseUrl, model, apiKey);
    }

    /** Ist genug eingetragen, um loszulegen? */
    public boolean isComplete() {
        return !baseUrl.isBlank() && !model.isBlank()
                && (hasApiKey() || !provider.needsKey() || toConfig().isLocal());
    }
}
