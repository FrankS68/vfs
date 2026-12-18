package consulting.segieth.changelog;

import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.UIDetachedException;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.markdown.Markdown;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.auth.AnonymousAllowed;

import consulting.segieth.changelog.Changelog.Section;
import consulting.segieth.update.UpdateInfo;
import consulting.segieth.admin.AdminView;
import consulting.segieth.update.UpdateService;
import consulting.segieth.update.UpdateService.Installed;
import consulting.segieth.update.UpdateService.Status;

/**
 * Änderungen je Version aus dem {@code CHANGELOG.md} im Jar. Markiert die
 * laufende Version; bietet die Windows-App ein Update an, steht oben, was es bringt.
 */
@Route("aenderungen")
@PageTitle("Änderungen")
@AnonymousAllowed
public class ChangelogView extends VerticalLayout {

    private final Changelog changelog = Changelog.bundled();
    private final Installed installed;
    private final UpdateService updates;
    private final VerticalLayout updateBox = new VerticalLayout();
    private UpdateInfo shownOffer;

    public ChangelogView(ObjectProvider<BuildProperties> buildProperties, ObjectProvider<UpdateService> updateService) {
        this.installed = UpdateService.installed(buildProperties.getIfAvailable());
        this.updates = updateService.getIfAvailable();
        setMaxWidth("900px");
        setSpacing(false);

        Span version = new Span("Installiert: " + installed.label());
        version.getStyle().set("color", "var(--lumo-secondary-text-color)");
        add(new H2("Änderungen"), version);

        updateBox.setVisible(false);
        updateBox.setPadding(true);
        updateBox.setSpacing(false);
        updateBox.getStyle()
                .set("margin-top", "var(--lumo-space-m)")
                .set("border", "2px solid var(--lumo-primary-color-50pct)")
                .set("border-radius", "var(--lumo-border-radius-l)")
                .set("background", "var(--lumo-primary-color-10pct)");
        add(updateBox);

        List<Section> sections = changelog.nonEmpty();
        if (sections.isEmpty()) {
            add(new Span("Keine Änderungsliste vorhanden."));
        }
        sections.forEach(section -> add(card(section, badge(section))));
    }

    @Override
    protected void onAttach(AttachEvent attachEvent) {
        super.onAttach(attachEvent);
        if (updates == null || !updates.isAvailable() || !AdminView.isAdmin()) {
            // Updates sind Sache des Admins
            return;
        }
        Status status = updates.status();
        UpdateInfo offer = status.offer();
        if (offer == null || offer.equals(shownOffer)) {
            return;
        }
        shownOffer = offer;
        UI ui = attachEvent.getUI();
        Thread thread = new Thread(() -> {
            Optional<Changelog> newer = updates.changelogFor(offer).map(Changelog::parse);
            try {
                ui.access(() -> showUpdate(offer, newer));
            } catch (UIDetachedException e) {
                // Seite schon verlassen
            }
        }, "vfs-changelog");
        thread.setDaemon(true);
        thread.start();
    }

    private void showUpdate(UpdateInfo offer, Optional<Changelog> newer) {
        updateBox.removeAll();
        H3 title = new H3("Mit dem Update auf " + offer.label() + " kommt");
        title.getStyle().set("margin-top", "0");
        updateBox.add(title);
        List<Section> fresh = newer.map(changelog::newIn).orElse(List.of());
        if (fresh.isEmpty()) {
            updateBox.add(new Span(newer.isPresent()
                    ? "Keine neuen Einträge in der Änderungsliste."
                    : "Für dieses Update ist keine Änderungsliste veröffentlicht."));
        }
        fresh.forEach(section -> updateBox.add(card(section, null)));
        updateBox.add(new Span("Laden und einspielen: „Updates“ im Menü."));
        updateBox.setVisible(true);
    }

    /** Hinweis neben der Überschrift, z.B. „installiert“; {@code null} für keinen. */
    private String badge(Section section) {
        if (section.unreleased()) {
            return switch (installed.channel()) {
                case "snapshot" -> "in " + installed.label() + " enthalten";
                case "local" -> "lokal gebaut";
                default -> null;
            };
        }
        return "release".equals(installed.channel()) && section.version().equals(installed.version())
                ? "installiert"
                : null;
    }

    private static Component card(Section section, String badge) {
        H3 heading = new H3(section.unreleased() ? "Seit dem letzten Release" : section.heading());
        heading.getStyle().set("margin", "0");
        HorizontalLayout head = new HorizontalLayout(heading);
        head.setDefaultVerticalComponentAlignment(FlexComponent.Alignment.CENTER);
        if (badge != null) {
            Span chip = new Span(badge);
            chip.getStyle()
                    .set("background", "var(--lumo-success-color-10pct)")
                    .set("color", "var(--lumo-success-text-color)")
                    .set("padding", "2px 10px")
                    .set("border-radius", "12px")
                    .set("font-size", "var(--lumo-font-size-s)");
            head.add(chip);
        }
        Markdown body = new Markdown(section.body());
        body.setWidthFull();
        Div card = new Div(head, body);
        card.setWidthFull();
        card.getStyle().set("margin-top", "var(--lumo-space-l)");
        return card;
    }
}
