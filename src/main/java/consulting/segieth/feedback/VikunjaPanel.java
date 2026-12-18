package consulting.segieth.feedback;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.IntegerField;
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
    final IntegerField project = new IntegerField("Projekt-Nummer");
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
        project.setHelperText("steht in der Adresse des Projekts: …/projects/7 → 7");
        project.setMin(1);
        if (settings.getProjectId() != null) project.setValue(settings.getProjectId().intValue());

        token.setWidthFull();
        token.setRevealButtonVisible(false);
        token.setHelperText("In Vikunja unter Einstellungen → API-Tokens anlegen, mit den Rechten "
                + "„Projekte“ (lesen) und „Aufgaben“ (anlegen). Bleibt nur in der lokalen Datenbank.");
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
        return project.getValue() == null ? null : project.getValue().longValue();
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
