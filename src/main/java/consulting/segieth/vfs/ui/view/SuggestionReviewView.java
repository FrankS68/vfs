package consulting.segieth.vfs.ui.view;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Image;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.FlexLayout;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;

import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

import consulting.segieth.base.ui.MainLayout;
import consulting.segieth.vfs.ai.AiSuggestionService;
import consulting.segieth.vfs.ai.AiSuggestionService.PathCount;
import consulting.segieth.vfs.domain.ImageFile;
import de.witchcafe.auth.CurrentUser;
import jakarta.annotation.security.PermitAll;

/**
 * Seite „KI-Vorschläge“ (Menü, nur angemeldet): die Vorschläge der KI nach Tag
 * gruppiert. Pro Tag die Bilder als Kacheln, alle angehakt; falsche abhaken,
 * dann bekommen die angehakten den Tag und für die anderen ist der Vorschlag verworfen.
 */
@Route(SuggestionReviewView.ROUTE)
@PageTitle("KI-Vorschläge")
@PermitAll
public class SuggestionReviewView extends VerticalLayout {

    public static final String ROUTE = "ki-vorschlaege";

    /** So viele Kacheln auf einmal; der Rest kommt nach dem Übernehmen. */
    static final int PAGE = 120;

    private final AiSuggestionService service;
    private final String userId;
    private final Checkbox publicTags = new Checkbox("Neue Tags öffentlich");
    private final VerticalLayout body = new VerticalLayout();

    public SuggestionReviewView(AiSuggestionService service, CurrentUser currentUser) {
        this.service = service;
        this.userId = currentUser.require().getUserId().toString();
        setMaxWidth("1100px");
        body.setPadding(false);
        publicTags.setTooltipText("Tags, die beim Übernehmen neu angelegt werden, sehen auch andere Benutzer");
        HorizontalLayout head = new HorizontalLayout(new H2("✨ KI-Vorschläge"), publicTags);
        head.setDefaultVerticalComponentAlignment(HorizontalLayout.Alignment.BASELINE);
        head.setWidthFull();
        head.setJustifyContentMode(JustifyContentMode.BETWEEN);
        add(head, body);
        showOverview();
    }

    /** Menü-Abzeichen mit der Zahl der offenen Vorschläge auffrischen. */
    private void onChange() {
        getUI().ifPresent(MainLayout::refreshBadges);
    }

    /** Übersicht: ein Eintrag pro vorgeschlagenem Tag, die häufigsten zuerst. */
    private void showOverview() {
        body.removeAll();
        List<PathCount> paths = service.openByPath(userId);
        if (paths.isEmpty()) {
            body.add(new Paragraph("Keine offenen Vorschläge. Neue holst du über „✨ KI-Vorschläge holen“ "
                    + "im Kontextmenü eines Ordners im FileSystem Tree oder für ausgewählte Bilder in der Galerie."));
            return;
        }
        Paragraph intro = new Paragraph("Wähle einen Tag, prüfe die Bilder und übernimm ihn für die passenden. "
                + "„neu“: den Tag gibt es noch nicht, er wird beim Übernehmen angelegt.");
        intro.getStyle().set("color", "var(--lumo-secondary-text-color)");
        body.add(intro);
        for (PathCount pc : paths) {
            Span name = new Span(pc.path());
            name.getStyle().set("font-weight", "600");
            Span count = new Span(pc.count() + (pc.count() == 1 ? " Bild" : " Bilder"));
            count.getStyle().set("color", "var(--lumo-secondary-text-color)").set("font-size", "0.9em");
            HorizontalLayout row = new HorizontalLayout(name);
            if (!pc.exists()) {
                Span neu = new Span("neu");
                neu.getElement().getThemeList().add("badge contrast small");
                row.add(neu);
            }
            Button review = new Button("Prüfen", e -> showPath(pc.path()));
            review.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_PRIMARY);
            review.getElement().setAttribute("aria-label", "Vorschlag " + pc.path() + " prüfen");
            row.add(count, review);
            row.setDefaultVerticalComponentAlignment(HorizontalLayout.Alignment.CENTER);
            row.getStyle().set("padding", "4px 0").set("border-bottom", "1px solid var(--lumo-contrast-10pct)");
            row.setWidthFull();
            count.getStyle().set("margin-left", "auto");
            body.add(row);
        }
    }

    /** Die Bilder zu einem vorgeschlagenen Tag, alle angehakt. */
    private void showPath(String path) {
        body.removeAll();
        List<ImageFile> all = service.filesFor(userId, path);
        if (all.isEmpty()) {
            showOverview();
            return;
        }
        List<ImageFile> shown = all.size() > PAGE ? all.subList(0, PAGE) : all;
        Map<Long, Checkbox> checks = new LinkedHashMap<>();

        Span title = new Span(path);
        title.getStyle().set("font-weight", "700").set("font-size", "1.1em");
        Span info = new Span(all.size() > shown.size()
                ? "die ersten " + shown.size() + " von " + all.size() + " Bildern"
                : all.size() + (all.size() == 1 ? " Bild" : " Bilder"));
        info.getStyle().set("color", "var(--lumo-secondary-text-color)");
        Button back = new Button("← Alle Vorschläge", e -> showOverview());
        back.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
        Button allOn = new Button("Alle anhaken", e -> checks.values().forEach(c -> c.setValue(true)));
        Button allOff = new Button("Alle abhaken", e -> checks.values().forEach(c -> c.setValue(false)));
        allOn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
        allOff.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
        HorizontalLayout head = new HorizontalLayout(back, title, info, allOn, allOff);
        head.setDefaultVerticalComponentAlignment(HorizontalLayout.Alignment.CENTER);
        head.setWidthFull();
        head.setFlexGrow(1, info);

        Paragraph hint = new Paragraph("Abhaken, was nicht passt (Klick aufs Bild). Die angehakten bekommen den Tag, "
                + "bei den anderen wird der Vorschlag verworfen.");
        hint.getStyle().set("color", "var(--lumo-secondary-text-color)").set("font-size", "0.85em").set("margin", "0");

        Button apply = new Button();
        apply.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        Runnable label = () -> {
            long on = checks.values().stream().filter(Checkbox::getValue).count();
            apply.setText(on == checks.size()
                    ? "„" + path + "“ für alle " + on + " übernehmen"
                    : "Für " + on + " übernehmen, " + (checks.size() - on) + " verwerfen");
        };

        FlexLayout tiles = new FlexLayout();
        tiles.setFlexWrap(FlexLayout.FlexWrap.WRAP);
        tiles.getStyle().set("gap", "10px");
        for (ImageFile image : shown) {
            Checkbox cb = new Checkbox(true);
            cb.getElement().setAttribute("aria-label", image.getName());
            checks.put(image.getId(), cb);
            Div tile = tile(image, cb);
            cb.addValueChangeListener(e -> {
                tile.getStyle().set("opacity", e.getValue() ? "1" : "0.35");
                label.run();
            });
            tiles.add(tile);
        }
        label.run();

        apply.addClickListener(e -> {
            List<Long> yes = new ArrayList<>(), no = new ArrayList<>();
            checks.forEach((id, cb) -> (cb.getValue() ? yes : no).add(id));
            int added = service.accept(userId, path, yes, publicTags.getValue());
            service.reject(userId, path, no);
            Notification.show("„" + path + "“ an " + added + (added == 1 ? " Bild" : " Bilder") + " vergeben"
                    + (no.isEmpty() ? "" : ", " + no.size() + " verworfen"), 3000, Notification.Position.BOTTOM_START)
                    .addThemeVariants(NotificationVariant.LUMO_SUCCESS);
            onChange();
            if (all.size() > shown.size()) showPath(path); else showOverview();
        });
        Button rejectAll = new Button("Für alle verwerfen", e -> {
            service.reject(userId, path, new ArrayList<>(checks.keySet()));
            onChange();
            if (all.size() > shown.size()) showPath(path); else showOverview();
        });
        rejectAll.addThemeVariants(ButtonVariant.LUMO_ERROR, ButtonVariant.LUMO_TERTIARY);
        HorizontalLayout actions = new HorizontalLayout(apply, rejectAll);

        body.add(head, hint, actions, tiles);
    }

    private static Div tile(ImageFile image, Checkbox cb) {
        Component picture;
        if (image.hasThumbnail()) {
            Image img = new Image(ImageSources.thumbnail(image), image.getName());
            img.setWidth("160px");
            img.setHeight("120px");
            img.getStyle().set("object-fit", "cover").set("border-radius", "4px").set("display", "block");
            picture = img;
        } else {
            Div placeholder = new Div(new Span("🖼"));
            placeholder.setWidth("160px");
            placeholder.setHeight("120px");
            placeholder.getStyle().set("display", "flex").set("align-items", "center").set("justify-content", "center")
                    .set("background", "var(--lumo-contrast-5pct)").set("font-size", "2em").set("border-radius", "4px");
            picture = placeholder;
        }
        Span name = new Span(image.getName());
        name.getStyle().set("font-size", "0.75em").set("overflow", "hidden").set("text-overflow", "ellipsis")
                .set("white-space", "nowrap").set("max-width", "160px").set("display", "block");
        name.getElement().setAttribute("title", image.getAddress());
        Div tile = new Div(picture, name, cb);
        tile.getStyle().set("position", "relative").set("cursor", "pointer").set("width", "160px");
        cb.getStyle().set("position", "absolute").set("top", "2px").set("left", "2px")
                .set("background", "rgba(255,255,255,0.85)").set("border-radius", "4px");
        picture.getElement().addEventListener("click", e -> cb.setValue(!cb.getValue()));
        return tile;
    }
}
