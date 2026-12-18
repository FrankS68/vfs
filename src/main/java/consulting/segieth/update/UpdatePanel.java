package consulting.segieth.update;

import java.io.IOException;
import java.util.function.Supplier;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.UIDetachedException;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.select.Select;

import consulting.segieth.update.UpdateService.Channel;
import consulting.segieth.update.UpdateService.State;
import consulting.segieth.update.UpdateService.Status;

/**
 * Unten im Seitenmenü (nur VFS.exe / VFS-java.cmd unter Windows): laufende
 * Version, Kanal Release/Snapshot und je nach Zustand „Nach Updates suchen“,
 * „Update laden“ oder „Jetzt neu starten“; daneben ↻ zum erneuten Prüfen, auch
 * wenn schon ein Update geladen ist.
 */
public class UpdatePanel extends VerticalLayout {

    private final UpdateService updates;
    private final Span statusText = new Span();
    private final Button action = new Button();
    private final Button refresh = new Button(VaadinIcon.REFRESH.create());

    public UpdatePanel(UpdateService updates) {
        this.updates = updates;
        setPadding(true);
        setSpacing(false);
        getStyle().set("font-size", "var(--lumo-font-size-s)");

        Span version = new Span("Version " + updates.installed().label());
        version.getStyle().set("color", "var(--lumo-secondary-text-color)");

        Select<Channel> channel = new Select<>();
        channel.setLabel("Updates");
        channel.setItems(Channel.values());
        channel.setItemLabelGenerator(Channel::label);
        channel.setValue(updates.channel());
        channel.setWidthFull();
        channel.setTooltipText("Release: nur freigegebene Versionen. Snapshot: jeder Stand von main.");
        channel.addValueChangeListener(e -> {
            if (!e.isFromClient() || e.getValue() == null) {
                return;
            }
            try {
                updates.setChannel(e.getValue());
                runInBackground(updates::check, "prüfe …");
            } catch (IOException ex) {
                Notification.show("Kanal nicht gespeichert: " + ex.getMessage(), 5000,
                        Notification.Position.BOTTOM_START).addThemeVariants(NotificationVariant.LUMO_ERROR);
            }
        });

        statusText.getStyle().set("color", "var(--lumo-secondary-text-color)");
        action.addThemeVariants(ButtonVariant.LUMO_SMALL);
        action.setMinWidth("0"); // teilt sich die Zeile mit ↻
        action.addClickListener(e -> onAction());

        refresh.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_ICON);
        refresh.setTooltipText("Erneut nach Updates suchen");
        refresh.setAriaLabel("Erneut nach Updates suchen");
        refresh.addClickListener(e -> runInBackground(updates::check, "prüfe …"));

        HorizontalLayout actions = new HorizontalLayout(action, refresh);
        actions.setWidthFull();
        actions.setSpacing(false);
        actions.getStyle().set("gap", "var(--lumo-space-xs)");
        actions.setDefaultVerticalComponentAlignment(FlexComponent.Alignment.CENTER);
        actions.setFlexGrow(1, action);

        add(version, channel, statusText, actions);
        show(updates.status());
    }

    @Override
    protected void onAttach(AttachEvent attachEvent) {
        super.onAttach(attachEvent);
        show(updates.status());
    }

    private void onAction() {
        Status status = updates.status();
        switch (status.state()) {
            case VERFUEGBAR -> runInBackground(updates::download, "wird geladen …");
            case BEREIT -> restart();
            case WIRD_GELADEN -> {
                // läuft schon
            }
            default -> runInBackground(updates::check, "prüfe …");
        }
    }

    private void restart() {
        try {
            updates.restart();
            action.setEnabled(false);
            statusText.setText("VFS startet neu, diese Seite lädt sich gleich von selbst neu.");
            Notification.show("VFS startet neu und spielt das Update ein. Diese Seite lädt sich danach von selbst neu.", 8000, Notification.Position.MIDDLE);
        } catch (IOException e) {
            Notification.show("Neustart fehlgeschlagen: " + e.getMessage(), 6000, Notification.Position.BOTTOM_START)
                    .addThemeVariants(NotificationVariant.LUMO_ERROR);
        }
    }

    /** Prüfen/Laden dauert (Netz, 150 MB): im Hintergrund, Anzeige per Push. */
    private void runInBackground(Supplier<Status> work, String busyText) {
        UI ui = UI.getCurrent();
        action.setEnabled(false);
        refresh.setEnabled(false);
        statusText.setText(busyText);
        Thread thread = new Thread(() -> {
            Status result = work.get();
            try {
                ui.access(() -> show(result));
            } catch (UIDetachedException e) {
                // Browser-Tab schon zu
            }
        }, "vfs-update");
        thread.setDaemon(true);
        thread.start();
    }

    private void show(Status status) {
        statusText.setText(status.message() != null ? status.message() : "");
        action.setEnabled(true);
        // beim Laden nicht dazwischenfragen; „Nach Updates suchen“ macht ↻ sonst überflüssig
        refresh.setEnabled(status.state() != State.WIRD_GELADEN);
        refresh.setVisible(status.state() == State.VERFUEGBAR || status.state() == State.BEREIT);
        action.removeThemeVariants(ButtonVariant.LUMO_PRIMARY);
        switch (status.state()) {
            case VERFUEGBAR -> {
                action.setText("Update " + status.offer().label() + " laden");
                action.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
            }
            case WIRD_GELADEN -> {
                action.setText("Wird geladen …");
                action.setEnabled(false);
            }
            case BEREIT -> {
                action.setText("Jetzt neu starten");
                action.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
            }
            default -> action.setText("Nach Updates suchen");
        }
    }
}
