package consulting.segieth.feedback;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.Autocomplete;
import com.vaadin.flow.component.textfield.PasswordField;
import com.vaadin.flow.component.textfield.TextField;

import consulting.segieth.feedback.VikunjaClient.VikunjaException;

/**
 * Administration → „💡 Wünsche (Vikunja)“: wohin „Das ist doof“ die Wünsche schickt.
 * Der gespeicherte Token wird nie wieder angezeigt.
 */
public class VikunjaPanel extends VerticalLayout {

    static final String SAVED = "gespeichert – leer lassen, um ihn zu behalten";

    final TextField url = new TextField("Vikunja-Adresse");
    final TextField project = new TextField("Projekt");
    final PasswordField token = new PasswordField("API-Token");
    final Button forget = new Button("Token löschen");
    final Button test = new Button("Verbindung testen");
    final Button save = new Button("Speichern");

    private final WishService wishes;

    public VikunjaPanel(WishService wishes) {
        this.wishes = wishes;
        setMaxWidth("640px");
        VikunjaSettings settings = wishes.settings();

        Paragraph intro = new Paragraph("Der Knopf „👎 Das ist doof“ oben rechts legt Wünsche der Benutzer als "
                + "Aufgabe in einem Vikunja-Projekt an.");

        url.setWidthFull();
        url.setPlaceholder("https://vikunja.fritz.box");
        url.setValue(settings.getBaseUrl());
        project.setWidthFull();
        project.setPlaceholder("15 oder die Adresse des Projekts");
        project.setHelperText("Nummer oder einfach die Adresse des Projekts aus dem Browser einfügen: "
                + "…/projects/15/61 → 15 (die zweite Zahl ist nur die Ansicht)");
        if (settings.getProjectId() != null) project.setValue(settings.getProjectId().toString());
        // eingefügte Projekt-Adresse: Nummer herausziehen, fehlende Vikunja-Adresse gleich mit
        project.addValueChangeListener(e -> {
            String link = e.getValue();
            Long id = WishService.projectId(link);
            if (id == null) {
                project.setInvalid(!link.isBlank());
                project.setErrorMessage("Nummer des Projekts oder seine Adresse, z. B. …/projects/15/61");
                return;
            }
            project.setInvalid(false);
            String base = WishService.baseUrl(link);
            if (base != null && url.getValue().isBlank()) url.setValue(base);
            if (!link.strip().equals(id.toString())) project.setValue(id.toString());
        });

        token.setWidthFull();
        token.setRevealButtonVisible(false);
        // sonst setzt der Browser gern ein gespeichertes Passwort ein
        token.setAutocomplete(Autocomplete.NEW_PASSWORD);
        token.setHelperText("In Vikunja unter Einstellungen → API-Tokens anlegen (beginnt mit „tk_“), mit den "
                + "Rechten „" + VikunjaClient.RIGHT_PROJECT + "“, „" + VikunjaClient.RIGHT_TASK + "“ und, für den "
                + "Stand unter „Meine Wünsche“, „" + VikunjaClient.RIGHT_STATUS + "“. Bleibt nur in der lokalen Datenbank.");
        token.setPlaceholder(settings.hasApiToken() ? SAVED : "");

        forget.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_ERROR, ButtonVariant.LUMO_SMALL);
        forget.setVisible(settings.hasApiToken());
        forget.addClickListener(e -> {
            wishes.forgetToken();
            token.setPlaceholder("");
            forget.setVisible(false);
            Notification.show("Token gelöscht", 2000, Notification.Position.BOTTOM_START);
        });

        test.addClickListener(e -> test());
        save.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        save.addClickListener(e -> save());

        add(intro, url, project, token, forget, new HorizontalLayout(test, save));
    }

    private Long projectId() {
        return WishService.projectId(project.getValue());
    }

    private void test() {
        try {
            String title = wishes.test(url.getValue(), projectId(), token.getValue());
            Notification.show("Verbunden: Projekt „" + title + "“", 4000, Notification.Position.BOTTOM_START)
                    .addThemeVariants(NotificationVariant.LUMO_SUCCESS);
        } catch (VikunjaException ex) {
            Notification.show(ex.getMessage(), 8000, Notification.Position.MIDDLE)
                    .addThemeVariants(NotificationVariant.LUMO_ERROR);
        }
    }

    private void save() {
        VikunjaSettings saved = wishes.save(url.getValue(), projectId(), token.getValue());
        token.clear();
        token.setPlaceholder(saved.hasApiToken() ? SAVED : "");
        forget.setVisible(saved.hasApiToken());
        Notification.show(saved.isComplete() ? "Gespeichert" : "Gespeichert – es fehlt noch "
                + (saved.getBaseUrl().isBlank() ? "die Adresse" : saved.getProjectId() == null ? "das Projekt" : "der Token"),
                3000, Notification.Position.BOTTOM_START);
    }
}
