package consulting.segieth.feedback;

import com.vaadin.flow.component.Key;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Anchor;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.data.value.ValueChangeMode;

import consulting.segieth.feedback.VikunjaClient.Task;
import consulting.segieth.feedback.VikunjaClient.VikunjaException;

/** „👎 Das ist doof“: kurz aufschreiben, was stört; landet als Aufgabe in Vikunja. */
public class WishDialog extends Dialog {

    final TextArea text = new TextArea("Was ist doof? Was wäre besser?");
    final Button send = new Button("Wunsch abschicken");

    public WishDialog(WishService wishes, WishService.Context context) {
        setHeaderTitle("👎 Das ist doof");
        setWidth("min(560px, 95vw)");

        boolean configured = wishes.isConfigured();
        text.setWidthFull();
        text.setMinHeight("160px");
        text.setMaxLength(5000);
        text.setPlaceholder("z. B. „In der Gallery möchte ich nach Datum sortieren können.“");
        text.setHelperText("Die erste Zeile wird der Titel. Seite („" + context.page() + "“), dein Name und die "
                + "VFS-Version gehen mit.");
        text.setValueChangeMode(ValueChangeMode.EAGER);
        text.setEnabled(configured);

        VerticalLayout layout = new VerticalLayout();
        layout.setPadding(false);
        if (!configured) {
            Paragraph hint = new Paragraph("Wünsche gehen nach Vikunja, das ist aber noch nicht eingerichtet. "
                    + "Ein Admin trägt es unter „⚙ Administration“ → „💡 Wünsche (Vikunja)“ ein.");
            hint.getStyle().set("color", "var(--lumo-error-text-color)");
            layout.add(hint);
        }
        layout.add(text);
        add(layout);

        send.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        send.setEnabled(false);
        text.addValueChangeListener(e -> send.setEnabled(configured && !e.getValue().isBlank()));
        send.addClickShortcut(Key.ENTER, com.vaadin.flow.component.KeyModifier.CONTROL).listenOn(this);
        send.addClickListener(e -> {
            send.setEnabled(false);
            try {
                Task task = wishes.submit(text.getValue(), context);
                close();
                thanks(task);
            } catch (VikunjaException ex) {
                send.setEnabled(true);
                Notification.show(ex.getMessage(), 8000, Notification.Position.MIDDLE)
                        .addThemeVariants(NotificationVariant.LUMO_ERROR);
            }
        });
        Button cancel = new Button("Abbrechen", e -> close());
        cancel.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        getFooter().add(cancel, send);
    }

    private static void thanks(Task task) {
        Notification n = new Notification();
        n.addThemeVariants(NotificationVariant.LUMO_SUCCESS);
        n.setDuration(8000);
        n.setPosition(Notification.Position.BOTTOM_START);
        Anchor link = new Anchor(task.url(), task.identifier());
        link.setTarget("_blank");
        link.getStyle().set("color", "inherit").set("text-decoration", "underline");
        // ein Absatz, damit der Text als Ganzes umbricht
        com.vaadin.flow.component.html.Div row = new com.vaadin.flow.component.html.Div(
                new Span("Danke! Dein Wunsch steht in Vikunja: "), link,
                new Span(". Alle deine Wünsche: „Meine Wünsche“ im Menü."));
        n.add(row);
        n.open();
    }
}
