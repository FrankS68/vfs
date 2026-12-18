package consulting.segieth.vfs.ui.view;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dialog.Dialog;

import consulting.segieth.vfs.ai.AiSuggestionService;

/** {@link AiSettingsForm} als Dialog, wenn ein KI-Lauf noch keine Einstellungen hat. */
class AiSettingsDialog extends Dialog {

    AiSettingsDialog(AiSuggestionService service, String userId, Runnable onSaved) {
        setHeaderTitle("KI-Einstellungen");
        setWidth("620px");
        AiSettingsForm form = new AiSettingsForm(service, userId);
        add(form);
        Button save = new Button("Speichern", e -> {
            if (!form.save()) return;
            close();
            onSaved.run();
        });
        save.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        getFooter().add(new Button("Abbrechen", e -> close()), save);
    }
}
