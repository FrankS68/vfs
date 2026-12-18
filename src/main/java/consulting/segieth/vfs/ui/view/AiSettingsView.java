package consulting.segieth.vfs.ui.view;

import java.time.format.DateTimeFormatter;
import java.util.List;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

import consulting.segieth.vfs.ai.AiLock;
import consulting.segieth.vfs.ai.AiSuggestionService;
import de.witchcafe.auth.CurrentUser;
import jakarta.annotation.security.PermitAll;

/** Seite „KI-Einstellungen“ (Menü unter „FileSystem Tree“, nur angemeldet), mit der Liste der Sperren. */
@Route(AiSettingsView.ROUTE)
@PageTitle("KI-Einstellungen")
@PermitAll
public class AiSettingsView extends VerticalLayout {

    public static final String ROUTE = "ki-einstellungen";

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final AiSuggestionService service;
    private final VerticalLayout lockList = new VerticalLayout();

    public AiSettingsView(AiSuggestionService service, CurrentUser currentUser) {
        this.service = service;
        setMaxWidth("680px");
        AiSettingsForm form = new AiSettingsForm(service, currentUser.require().getUserId().toString());
        Button save = new Button("Speichern", e -> {
            if (form.save()) {
                Notification.show("KI-Einstellungen gespeichert", 2500, Notification.Position.BOTTOM_START)
                        .addThemeVariants(NotificationVariant.LUMO_SUCCESS);
            }
        });
        save.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        lockList.setPadding(false);
        lockList.setSpacing(false);
        add(new H2("KI-Einstellungen"), form, save, new H3("🔒 Nie an KI senden"), lockList);
        showLocks();
    }

    private void showLocks() {
        lockList.removeAll();
        List<AiLock> locks = service.allLocks();
        Paragraph hint = new Paragraph(locks.isEmpty()
                ? "Noch nichts gesperrt. Im FileSystem Tree über das Kontextmenü eines Ordners oder Bildes "
                        + "„🔒 Nie an KI senden“ wählen, in der Galerie für ausgewählte Bilder."
                : "Diese Ordner (mit allem darunter) und Bilder gehen nie an eine KI – für alle Benutzer.");
        hint.getStyle().set("color", "var(--lumo-secondary-text-color)").set("font-size", "0.9em").set("margin-top", "0");
        lockList.add(hint);
        for (AiLock lock : locks) {
            Span address = new Span(lock.getAddress());
            address.getStyle().set("overflow-wrap", "anywhere");
            Span meta = new Span(lock.getLockedAt().format(DATE));
            meta.getStyle().set("color", "var(--lumo-secondary-text-color)").set("font-size", "0.85em")
                    .set("white-space", "nowrap");
            Button remove = new Button("Aufheben", e -> {
                service.unlock(lock.getId());
                showLocks();
            });
            remove.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_TERTIARY);
            remove.getElement().setAttribute("aria-label", "Sperre für " + lock.getAddress() + " aufheben");
            HorizontalLayout row = new HorizontalLayout(address, meta, remove);
            row.setWidthFull();
            row.setFlexGrow(1, address);
            row.setDefaultVerticalComponentAlignment(HorizontalLayout.Alignment.CENTER);
            row.getStyle().set("border-bottom", "1px solid var(--lumo-contrast-10pct)").set("padding", "2px 0");
            lockList.add(row);
        }
    }
}
