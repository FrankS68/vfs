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

import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.QueryParameters;
import com.vaadin.flow.router.Route;

import consulting.segieth.base.ui.MainLayout;
import consulting.segieth.vfs.ai.AiSuggestionService;
import consulting.segieth.vfs.ai.AiSuggestionService.Locked;
import consulting.segieth.vfs.ai.AiSuggestionService.PathCount;
import consulting.segieth.vfs.domain.ImageFile;
import consulting.segieth.vfs.service.ProcessLogger;
import de.witchcafe.auth.CurrentUser;
import jakarta.annotation.security.PermitAll;

/**
 * Seite „KI-Vorschläge“ (Menü, nur angemeldet): die Vorschläge der KI nach Tag
 * gruppiert. Pro Tag die Bilder als Kacheln, alle angehakt; falsche abhaken,
 * dann bekommen die angehakten den Tag und für die anderen ist der Vorschlag verworfen.
 * Darunter, was nicht an die KI ging: Bilder mit Gesicht (gleich sperrbar) und die Sperren.
 */
@Route(SuggestionReviewView.ROUTE)
@PageTitle("KI-Vorschläge")
@PermitAll
public class SuggestionReviewView extends VerticalLayout implements BeforeEnterObserver {

    public static final String ROUTE = "ki-vorschlaege";
    /** {@code ?zeige=gesichter} oder {@code ?zeige=gesperrt} öffnet gleich die Kategorie. */
    public static final String SHOW_PARAM = "zeige";
    public static final String FACES = "gesichter";
    public static final String SENT = "gesendet";
    public static final String WOULD_SEND = "wuerde";
    public static final String LOCKED = "gesperrt";

    /** Link auf die Seite mit einer Kategorie, z. B. aus der Meldung am Ende eines Laufs. */
    public static QueryParameters show(String category) {
        return QueryParameters.of(SHOW_PARAM, category);
    }

    /** So viele Kacheln auf einmal; der Rest kommt nach dem Übernehmen. */
    static final int PAGE = 120;

    private final AiSuggestionService service;
    private final ProcessLogger processLogger;
    private final String userId;
    private final Checkbox publicTags = new Checkbox("Neue Tags öffentlich");
    private final VerticalLayout body = new VerticalLayout();

    public SuggestionReviewView(AiSuggestionService service, ProcessLogger processLogger, CurrentUser currentUser) {
        this.service = service;
        this.processLogger = processLogger;
        this.userId = currentUser.require().getUserId().toString();
        setMaxWidth("1100px");
        body.setPadding(false);
        publicTags.setTooltipText("Tags, die beim Übernehmen neu angelegt werden, sehen auch andere Benutzer");
        HorizontalLayout head = new HorizontalLayout(new H2("✨ KI-Vorschläge"), publicTags);
        head.setDefaultVerticalComponentAlignment(HorizontalLayout.Alignment.BASELINE);
        head.setWidthFull();
        head.setJustifyContentMode(JustifyContentMode.BETWEEN);
        add(head, body);
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        String category = event.getLocation().getQueryParameters().getSingleParameter(SHOW_PARAM).orElse("");
        switch (category) {
            case FACES -> showFaces();
            case SENT -> showSent();
            case WOULD_SEND -> showWouldSend();
            case LOCKED -> showLocked();
            default -> showOverview();
        }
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
            addHeldBack();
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
        addHeldBack();
    }

    /** Unter der Übersicht: was an die KI ging und was nicht. */
    private void addHeldBack() {
        Span title = new Span("Bilder und KI");
        title.getStyle().set("font-weight", "700").set("margin-top", "var(--lumo-space-l)");
        body.add(title);
        int would = service.wouldBeSent(userId).size();
        body.add(categoryRow("📋 Geprüft – würde an die KI gehen",
                would == 0 ? "keine (erst „🙂 Nur prüfen“)" : would + (would == 1 ? " Bild" : " Bilder"),
                would > 0, this::showWouldSend));
        int sent = service.sentToAi(userId).size();
        body.add(categoryRow("📤 An die KI gesendet – kein Gesicht, nicht gesperrt",
                sent == 0 ? "keine" : sent + (sent == 1 ? " Bild" : " Bilder"),
                sent > 0, this::showSent));
        int faces = service.heldBackForFaces(userId).size();
        List<Locked> locked = service.locked();
        long images = locked.stream().filter(Locked::isImage).count();
        long folders = locked.size() - images;
        body.add(categoryRow("🙂 Mit Gesicht – geht nicht hinaus",
                faces == 0 ? "keine" : faces + (faces == 1 ? " Bild" : " Bilder"),
                faces > 0, this::showFaces));
        String lockCount = locked.isEmpty() ? "nichts gesperrt"
                : (folders > 0 ? folders + " Ordner" : "")
                  + (folders > 0 && images > 0 ? ", " : "")
                  + (images > 0 ? images + (images == 1 ? " Bild" : " Bilder") : "");
        body.add(categoryRow("🔒 Nie an KI senden", lockCount, !locked.isEmpty(), this::showLocked));
    }

    private static HorizontalLayout categoryRow(String name, String count, boolean enabled, Runnable open) {
        Span label = new Span(name);
        label.getStyle().set("font-weight", "600");
        Span info = new Span(count);
        info.getStyle().set("color", "var(--lumo-secondary-text-color)").set("font-size", "0.9em").set("margin-left", "auto");
        Button show = new Button("Ansehen", e -> open.run());
        show.addThemeVariants(ButtonVariant.LUMO_SMALL);
        show.setEnabled(enabled);
        show.getElement().setAttribute("aria-label", name + " ansehen");
        HorizontalLayout row = new HorizontalLayout(label, info, show);
        row.setDefaultVerticalComponentAlignment(HorizontalLayout.Alignment.CENTER);
        row.getStyle().set("padding", "4px 0").set("border-bottom", "1px solid var(--lumo-contrast-10pct)");
        row.setWidthFull();
        return row;
    }

    /** Kopfzeile einer Unterseite: zurück, Titel, Infotext, alle an/ab. */
    private HorizontalLayout subHead(String title, String info, Map<Long, Checkbox> checks) {
        Span t = new Span(title);
        t.getStyle().set("font-weight", "700").set("font-size", "1.1em");
        Span i = new Span(info);
        i.getStyle().set("color", "var(--lumo-secondary-text-color)");
        Button back = new Button("← Übersicht", e -> showOverview());
        back.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
        HorizontalLayout head = new HorizontalLayout(back, t, i);
        if (!checks.isEmpty()) {
            Button allOn = new Button("Alle anhaken", e -> checks.values().forEach(c -> c.setValue(true)));
            Button allOff = new Button("Alle abhaken", e -> checks.values().forEach(c -> c.setValue(false)));
            allOn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            allOff.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
            head.add(allOn, allOff);
        }
        head.setDefaultVerticalComponentAlignment(HorizontalLayout.Alignment.CENTER);
        head.setWidthFull();
        head.setFlexGrow(1, i);
        return head;
    }

    private static Paragraph hint(String text) {
        Paragraph hint = new Paragraph(text);
        hint.getStyle().set("color", "var(--lumo-secondary-text-color)").set("font-size", "0.85em").set("margin", "0");
        return hint;
    }

    /** Kacheln mit Häkchen; {@code onToggle} nach jeder Änderung. */
    private static FlexLayout tiles(List<ImageFile> images, boolean checked, Map<Long, Checkbox> checks, Runnable onToggle,
                                    String onText, String offText) {
        FlexLayout tiles = new FlexLayout();
        tiles.setFlexWrap(FlexLayout.FlexWrap.WRAP);
        tiles.getStyle().set("gap", "10px");
        for (ImageFile image : images) {
            Checkbox cb = new Checkbox(checked);
            cb.getElement().setAttribute("aria-label", image.getName());
            checks.put(image.getId(), cb);
            int index = checks.size() - 1;
            Div tile = tile(image, cb, () -> ReviewImageDialog.open(images, index, checks, onText, offText));
            tile.getStyle().set("opacity", checked ? "1" : "0.6");
            cb.addValueChangeListener(e -> {
                tile.getStyle().set("opacity", e.getValue() ? "1" : "0.6");
                onToggle.run();
            });
            tiles.add(tile);
        }
        return tiles;
    }

    /** Bilder, die wegen eines Gesichts hiergeblieben sind: alle angehakt, gleich sperren. */
    private void showFaces() {
        showToLock("🙂 Mit Gesicht – geht nicht hinaus", service.heldBackForFaces(userId), true,
                "Auf diesen Bildern hat VFS (auf diesem Rechner) ein Gesicht gefunden; an die KI gehen sie nicht, solange der Gesichtsschutz an ist. "
                        + "Gesperrt gehen sie auch nie hinaus, wenn der Gesichtsschutz einmal aus ist oder ein neuer "
                        + "Lauf sie nicht erkennt. Abhaken, was nicht gesperrt werden soll (Klick aufs Bild, 🔍 zeigt es groß).",
                "Keine Bilder mit Gesicht (gesperrte stehen unter „🔒 Nie an KI senden“).",
                this::showFaces, null);
    }

    /**
     * Ergebnis von „Nur prüfen“: was ein Lauf senden würde. Was nicht hinaus soll, anhaken und sperren,
     * den Rest mit „An die KI senden“ schicken.
     */
    private void showWouldSend() {
        Button send = new Button("✨ An die KI senden …", e -> AiRuns.start(service, processLogger, userId,
                "der Liste „Geprüft“", "geprüfte Bilder",
                again -> service.wouldBeSent(userId).stream().map(ImageFile::getId).toList(), this::showOverview));
        send.setTooltipText("Die Bilder dieser Liste an die KI senden (mit Rückfrage)");
        boolean protect = service.settingsFor(userId).isProtectFaces();
        showToLock("📋 Geprüft – würde an die KI gehen", service.wouldBeSent(userId), false,
                "Diese Bilder würde ein KI-Lauf senden: geprüft, kein Gesicht gefunden, nicht gesperrt, noch nicht "
                        + "gesendet. Was nicht hinausgehen soll, anhaken (Klick aufs Bild, 🔍 zeigt es groß) und sperren; den Rest mit "
                        + "„An die KI senden“ schicken."
                        + (protect ? "" : " ⚠ Der Gesichtsschutz ist aus: ein Lauf schickt auch die Bilder mit Gesicht."),
                "Keine geprüften Bilder offen. Vor einem Lauf in der Rückfrage „🙂 Nur prüfen“ wählen.",
                this::showWouldSend, send);
    }

    /** Bilder, die an die KI gingen: nichts angehakt; was nicht hätte gehen sollen, anhaken und sperren. */
    private void showSent() {
        showToLock("📤 An die KI gesendet", service.sentToAi(userId), false,
                "Diese Bilder hat die KI angesehen: Auf ihnen hat VFS kein Gesicht gefunden (oder der Schutz war aus), "
                        + "und sie waren nicht gesperrt. Ist eines dabei, das nicht hinausgehen soll – etwa ein übersehenes "
                        + "Gesicht –, anhaken (Klick aufs Bild, 🔍 zeigt es groß) und sperren: dann geht es nie wieder an eine KI.",
                "Keine gesendeten Bilder, die nicht gesperrt sind.",
                this::showSent, null);
    }

    /** Bilder als Kacheln mit „🔒 n Bilder sperren“ für die angehakten. */
    private void showToLock(String heading, List<ImageFile> all, boolean checked, String hintText, String empty,
                            Runnable again, Button extra) {
        body.removeAll();
        Map<Long, Checkbox> checks = new LinkedHashMap<>();
        if (all.isEmpty()) {
            body.add(subHead(heading, "", checks), new Paragraph(empty));
            return;
        }
        List<ImageFile> shown = all.size() > PAGE ? all.subList(0, PAGE) : all;
        String info = all.size() > shown.size()
                ? "die ersten " + shown.size() + " von " + all.size() + " Bildern"
                : all.size() + (all.size() == 1 ? " Bild" : " Bilder");
        Button lock = new Button();
        lock.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        Runnable label = () -> {
            long on = checks.values().stream().filter(Checkbox::getValue).count();
            lock.setText("🔒 " + on + (on == 1 ? " Bild" : " Bilder") + " sperren");
            lock.setEnabled(on > 0);
        };
        FlexLayout grid = tiles(shown, checked, checks, label, "🔒 Wird gesperrt", "Wird nicht gesperrt");
        label.run();
        lock.addClickListener(e -> {
            List<Long> ids = new ArrayList<>();
            checks.forEach((id, cb) -> { if (cb.getValue()) ids.add(id); });
            int n = service.lockAll(ids, userId);
            Notification.show("🔒 " + n + (n == 1 ? " Bild geht" : " Bilder gehen") + " nie an eine KI", 3000,
                    Notification.Position.BOTTOM_START).addThemeVariants(NotificationVariant.LUMO_SUCCESS);
            again.run();
        });
        HorizontalLayout actions = new HorizontalLayout(lock);
        if (extra != null) actions.add(extra);
        body.add(subHead(heading, info, checks), hint(hintText), actions, grid);
    }

    /** Alles mit „🔒 Nie an KI senden“: Ordner als Liste, Bilder als Kacheln. */
    private void showLocked() {
        body.removeAll();
        List<Locked> locked = service.locked();
        Map<Long, Checkbox> checks = new LinkedHashMap<>();
        List<ImageFile> images = locked.stream().filter(Locked::isImage).map(l -> (ImageFile) l.node()).toList();
        List<Locked> others = locked.stream().filter(l -> !l.isImage()).toList();
        body.add(subHead("🔒 Nie an KI senden", locked.size() + (locked.size() == 1 ? " Eintrag" : " Einträge"), checks),
                hint("Gilt für alle Benutzer und für alles unter einem gesperrten Ordner, auch für ein Modell auf "
                        + "diesem Rechner. Sperren im Kontextmenü des FileSystem Tree oder in der Galerie."));
        if (locked.isEmpty()) {
            body.add(new Paragraph("Nichts gesperrt."));
            return;
        }
        for (Locked l : others) {
            Span address = new Span((l.node() == null ? "" : "📁 ") + l.lock().getAddress());
            address.getStyle().set("overflow-wrap", "anywhere");
            Button remove = new Button("Aufheben", e -> {
                service.unlock(l.lock().getId());
                showLocked();
            });
            remove.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_TERTIARY);
            remove.getElement().setAttribute("aria-label", "Sperre für " + l.lock().getAddress() + " aufheben");
            HorizontalLayout row = new HorizontalLayout(address, remove);
            row.setWidthFull();
            row.setFlexGrow(1, address);
            row.setDefaultVerticalComponentAlignment(HorizontalLayout.Alignment.CENTER);
            row.getStyle().set("border-bottom", "1px solid var(--lumo-contrast-10pct)").set("padding", "2px 0");
            body.add(row);
        }
        if (!images.isEmpty()) {
            List<ImageFile> shown = images.size() > PAGE ? images.subList(0, PAGE) : images;
            Button unlock = new Button();
            unlock.addThemeVariants(ButtonVariant.LUMO_SMALL);
            Runnable label = () -> {
                long on = checks.values().stream().filter(Checkbox::getValue).count();
                unlock.setText("🔓 Sperre für " + on + (on == 1 ? " Bild" : " Bilder") + " aufheben");
                unlock.setEnabled(on > 0);
            };
            FlexLayout grid = tiles(shown, false, checks, label, "🔓 Sperre wird aufgehoben", "🔒 Bleibt gesperrt");
            label.run();
            unlock.addClickListener(e -> {
                List<Long> ids = new ArrayList<>();
                checks.forEach((id, cb) -> { if (cb.getValue()) ids.add(id); });
                service.unlockAll(ids);
                showLocked();
            });
            Span title = new Span(images.size() + (images.size() == 1 ? " gesperrtes Bild" : " gesperrte Bilder")
                    + (images.size() > shown.size() ? " (die ersten " + shown.size() + ")" : ""));
            title.getStyle().set("font-weight", "600").set("margin-top", "var(--lumo-space-m)");
            body.add(title, hint("Anhaken, was wieder an die KI darf."), new HorizontalLayout(unlock), grid);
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

        Paragraph hint = new Paragraph("Abhaken, was nicht passt (Klick aufs Bild, 🔍 zeigt es groß). Die angehakten bekommen den Tag, "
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
            int index = checks.size() - 1;
            Div tile = tile(image, cb, () -> ReviewImageDialog.open(shown, index, checks,
                    "✓ Bekommt „" + path + "“", "✕ Vorschlag wird verworfen"));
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

    /** Kachel: Klick aufs Bild schaltet das Häkchen, 🔍 öffnet das Einzelbild. */
    private static Div tile(ImageFile image, Checkbox cb, Runnable openSingle) {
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
        Button zoom = new Button("🔍", e -> openSingle.run());
        zoom.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_CONTRAST);
        zoom.setTooltipText("Einzelbild: groß ansehen, blättern, an- und abhaken");
        zoom.getElement().setAttribute("aria-label", image.getName() + " groß ansehen");
        zoom.getStyle().set("position", "absolute").set("top", "2px").set("right", "2px").set("margin", "0")
                .set("min-width", "0").set("padding", "0 6px").set("background", "rgba(255,255,255,0.85)");
        Div tile = new Div(picture, name, cb, zoom);
        tile.getStyle().set("position", "relative").set("cursor", "pointer").set("width", "160px");
        cb.getStyle().set("position", "absolute").set("top", "2px").set("left", "2px")
                .set("background", "rgba(255,255,255,0.85)").set("border-radius", "4px");
        picture.getElement().addEventListener("click", e -> cb.setValue(!cb.getValue()));
        picture.getElement().addEventListener("dblclick", e -> openSingle.run());
        return tile;
    }
}
