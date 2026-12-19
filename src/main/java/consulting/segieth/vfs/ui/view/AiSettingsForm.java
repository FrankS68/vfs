package consulting.segieth.vfs.ui.view;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.select.Select;
import com.vaadin.flow.component.textfield.IntegerField;
import com.vaadin.flow.component.textfield.PasswordField;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.value.ValueChangeMode;

import consulting.segieth.vfs.ai.AiConfig;
import consulting.segieth.vfs.ai.AiProvider;
import consulting.segieth.vfs.ai.AiSettings;
import consulting.segieth.vfs.ai.AiSuggestionService;
import consulting.segieth.vfs.ai.PreviewImage;
import consulting.segieth.vfs.ai.VisionClient.AiException;

/**
 * KI-Einstellungen eines Benutzers: Anbieter, Adresse, Modell und eigener API-Schlüssel
 * („bring your own API“). Der gespeicherte Schlüssel wird nie wieder angezeigt.
 * Steht auf der Seite {@link AiSettingsView} und im {@link AiSettingsDialog}.
 */
class AiSettingsForm extends VerticalLayout {

    private final AiSuggestionService service;
    private final AiSettings settings;
    private final Select<AiProvider> provider = new Select<>();
    private final TextField baseUrl = new TextField("Adresse der Schnittstelle");
    private final TextField model = new TextField("Modell");
    private final PasswordField apiKey = new PasswordField("API-Schlüssel");
    private final IntegerField maxTags = new IntegerField("Höchstens Vorschläge pro Bild");
    private final Checkbox protectFaces = new Checkbox("🙂 Bilder mit Gesichtern nie senden");
    private final Paragraph privacy = new Paragraph();
    private final Span testResult = new Span();

    private final Button forgetKey;

    AiSettingsForm(AiSuggestionService service, String userId) {
        this.service = service;
        this.settings = service.settingsFor(userId);
        setPadding(false);
        setSpacing(false);

        Paragraph intro = new Paragraph("VFS fragt ein Sprachmodell mit Bildverständnis nach passenden Tags. "
                + "Du bringst deinen eigenen Zugang mit: Mistral, OpenAI, OpenRouter oder jeder andere Anbieter "
                + "mit OpenAI-kompatibler Schnittstelle, auch ein lokales Ollama.");

        provider.setLabel("Anbieter");
        provider.setItems(AiProvider.values());
        provider.setItemLabelGenerator(AiProvider::label);
        provider.setValue(settings.getProvider());
        provider.setWidth("320px");
        provider.addValueChangeListener(e -> {
            if (e.isFromClient() && e.getValue() != AiProvider.CUSTOM) {
                baseUrl.setValue(e.getValue().baseUrl());
                model.setValue(e.getValue().model());
            }
            updateHints();
        });

        baseUrl.setValue(settings.getBaseUrl());
        baseUrl.setWidthFull();
        baseUrl.setHelperText("…/v1, VFS hängt /chat/completions an");
        baseUrl.setValueChangeMode(ValueChangeMode.LAZY);
        baseUrl.addValueChangeListener(e -> updateHints());
        model.setValue(settings.getModel());
        model.setWidthFull();
        model.setHelperText("Muss Bilder verstehen, z. B. mistral-small-latest, pixtral-large-latest, gpt-4.1-mini, gemma3, llava");

        apiKey.setWidthFull();
        apiKey.setRevealButtonVisible(false);
        apiKey.setAutocomplete(com.vaadin.flow.component.textfield.Autocomplete.NEW_PASSWORD); // kein gespeichertes Passwort einsetzen
        apiKey.setPlaceholder(settings.hasApiKey() ? "gespeichert – leer lassen, um ihn zu behalten" : "");

        forgetKey = new Button("Schlüssel löschen", e -> {
            service.forgetApiKey(userId);
            settings.setApiKey(null);
            apiKey.setPlaceholder("");
            e.getSource().setVisible(false);
            Notification.show("Schlüssel gelöscht", 2000, Notification.Position.BOTTOM_START);
        });
        forgetKey.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_ERROR, ButtonVariant.LUMO_SMALL);
        forgetKey.setVisible(settings.hasApiKey());

        maxTags.setMin(1);
        maxTags.setMax(10);
        maxTags.setStepButtonsVisible(true);
        maxTags.setValue(settings.getMaxTags());
        maxTags.setWidth("320px");

        protectFaces.setValue(settings.isProtectFaces());
        protectFaces.setHelperText("Vor dem Senden sucht VFS auf diesem Rechner nach Gesichtern; Bilder mit Gesicht "
                + "bleiben hier. Lieber eines zu viel als zu wenig – auch mal ein Tier oder Muster. "
                + "Ein Modell auf diesem Rechner (Ollama) bekommt alle Bilder, hinaus geht dann ja nichts. "
                + "Ordner und Bilder, die nie hinausgehen sollen, sperrst du im Kontextmenü mit „🔒 Nie an KI senden“.");
        protectFaces.getStyle().set("margin-top", "var(--lumo-space-m)");

        privacy.getStyle().set("font-size", "0.85em").set("color", "var(--lumo-secondary-text-color)");

        Button test = new Button("Verbindung testen", e -> test());
        test.addThemeVariants(ButtonVariant.LUMO_SMALL);
        testResult.getStyle().set("font-size", "0.85em");
        HorizontalLayout testRow = new HorizontalLayout(test, testResult);
        testRow.setDefaultVerticalComponentAlignment(HorizontalLayout.Alignment.CENTER);

        add(intro, provider, baseUrl, model, apiKey, forgetKey, maxTags, protectFaces, privacy, testRow);
        updateHints();
    }

    /** Speichert die Felder; {@code false} mit Hinweis, wenn etwas fehlt. */
    boolean save() {
        if (!apply()) return false;
        service.save(settings, apiKey.getValue());
        if (!apiKey.isEmpty()) {
            apiKey.clear();
            apiKey.setPlaceholder("gespeichert – leer lassen, um ihn zu behalten");
            forgetKey.setVisible(true);
        }
        return true;
    }

    /** Übernimmt die Felder in die Einstellungen; {@code false} mit Hinweis, wenn etwas fehlt. */
    private boolean apply() {
        if (baseUrl.getValue().isBlank() || model.getValue().isBlank()) {
            Notification.show("Adresse und Modell eintragen", 3000, Notification.Position.MIDDLE)
                    .addThemeVariants(NotificationVariant.LUMO_WARNING);
            return false;
        }
        settings.setProvider(provider.getValue());
        settings.setBaseUrl(baseUrl.getValue().strip());
        settings.setModel(model.getValue().strip());
        settings.setMaxTags(maxTags.getValue() == null ? 5 : Math.max(1, Math.min(10, maxTags.getValue())));
        settings.setProtectFaces(protectFaces.getValue());
        return true;
    }

    private AiConfig currentConfig() {
        String key = apiKey.getValue().isBlank() ? null : apiKey.getValue().strip();
        AiConfig saved = settings.toConfig();
        return new AiConfig(baseUrl.getValue().strip(), model.getValue().strip(), key != null ? key : saved.apiKey());
    }

    private void updateHints() {
        AiConfig config = new AiConfig(baseUrl.getValue(), model.getValue(), null);
        boolean local = config.isLocal();
        apiKey.setHelperText(local || !provider.getValue().needsKey()
                ? "Optional"
                : switch (provider.getValue()) {
                    case MISTRAL -> "Unter console.mistral.ai → API Keys anlegen";
                    case OPENAI -> "Unter platform.openai.com → API keys anlegen";
                    case OPENROUTER -> "Unter openrouter.ai → Keys anlegen";
                    default -> "";
                });
        privacy.setText(local
                ? "Das Modell läuft auf diesem Rechner: die Bilder verlassen ihn nicht."
                : "Für jedes Bild geht ein verkleinertes Vorschaubild (höchstens " + PreviewImage.MAX_SIDE
                        + " Pixel) an " + config.host() + ". Die Kosten rechnet der Anbieter über deinen "
                        + "Schlüssel ab. Vergeben wird nichts, bevor du einen Vorschlag übernimmst.");
    }

    private void test() {
        if (baseUrl.getValue().isBlank() || model.getValue().isBlank()) {
            testResult.setText("Adresse und Modell eintragen");
            return;
        }
        AiConfig config = currentConfig();
        UI ui = UI.getCurrent();
        testResult.getStyle().set("color", "var(--lumo-secondary-text-color)");
        testResult.setText("Frage " + config.host() + " …");
        Thread thread = new Thread(() -> {
            String text;
            boolean ok;
            try {
                String answer = service.test(config).strip().replaceAll("\\s+", " ");
                text = "✅ Antwort: " + (answer.length() > 120 ? answer.substring(0, 120) + " …" : answer);
                ok = true;
            } catch (AiException ex) {
                text = "❌ " + ex.getMessage();
                ok = false;
            } catch (RuntimeException ex) {
                text = "❌ " + ex.getMessage();
                ok = false;
            }
            String shown = text;
            boolean success = ok;
            ui.access(() -> {
                testResult.setText(shown);
                testResult.getStyle().set("color", success ? "var(--lumo-success-text-color)" : "var(--lumo-error-text-color)");
            });
        }, "vfs-ai-test");
        thread.setDaemon(true);
        thread.start();
    }
}
