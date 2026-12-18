package consulting.segieth.vfs.ui.view;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

import consulting.segieth.vfs.ai.AiSuggestionService;
import de.witchcafe.auth.CurrentUser;
import jakarta.annotation.security.PermitAll;

/** Seite „KI-Einstellungen“ (Menü unter „KI-Vorschläge“, nur angemeldet). */
@Route(AiSettingsView.ROUTE)
@PageTitle("KI-Einstellungen")
@PermitAll
public class AiSettingsView extends VerticalLayout {

    public static final String ROUTE = "ki-einstellungen";

    public AiSettingsView(AiSuggestionService service, CurrentUser currentUser) {
        setMaxWidth("680px");
        AiSettingsForm form = new AiSettingsForm(service, currentUser.require().getUserId().toString());
        Button save = new Button("Speichern", e -> {
            if (form.save()) {
                Notification.show("KI-Einstellungen gespeichert", 2500, Notification.Position.BOTTOM_START)
                        .addThemeVariants(NotificationVariant.LUMO_SUCCESS);
            }
        });
        save.addThemeVariants(ButtonVariant.LUMO_PRIMARY);

        int locks = service.allLocks().size();
        Paragraph lockHint = new Paragraph((locks == 0 ? "Noch nichts gesperrt. "
                : locks + (locks == 1 ? " Eintrag gesperrt. " : " Einträge gesperrt. "))
                + "Sperren im Kontextmenü des FileSystem Tree oder für ausgewählte Bilder in der Galerie; "
                + "die Liste zum Aufheben und die Bilder mit Gesicht stehen unter „KI-Vorschläge“.");
        lockHint.getStyle().set("color", "var(--lumo-secondary-text-color)").set("font-size", "0.9em").set("margin-top", "0");
        Button showLocks = new Button("Gesperrte ansehen", e -> UI.getCurrent().navigate(SuggestionReviewView.class,
                SuggestionReviewView.show(SuggestionReviewView.LOCKED)));
        showLocks.addThemeVariants(ButtonVariant.LUMO_SMALL);
        add(new H2("KI-Einstellungen"), form, save, new H3("🔒 Nie an KI senden"), lockHint, showLocks);
    }
}
