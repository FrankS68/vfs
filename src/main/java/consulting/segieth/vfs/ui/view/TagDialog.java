package consulting.segieth.vfs.ui.view;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Key;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.FlexComponent.Alignment;
import com.vaadin.flow.component.orderedlayout.FlexLayout;
import com.vaadin.flow.component.orderedlayout.FlexLayout.FlexWrap;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.value.ValueChangeMode;

import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.ImageFile;
import consulting.segieth.vfs.domain.Tag;
import consulting.segieth.vfs.service.TagService;
import de.witchcafe.auth.AppUserInfo;

/**
 * Tags einer oder vieler Dateien (oder Ordner) bearbeiten.
 * <ul>
 * <li>oben die zugewiesenen Tags; bei mehreren Dateien mit „3/40“, wenn nur ein Teil ihn trägt</li>
 * <li>Suchfeld: filtert die Tags, Enter weist den Treffer zu oder legt einen neuen Pfad an
 *     ({@code Urlaub/Kreta})</li>
 * <li>„Zuletzt“: die in dieser Sitzung zuletzt vergebenen Tags mit einem Klick</li>
 * </ul>
 * Ein Tag an einem Ordner gilt für alle Dateien darin (Galerie und Triage nach Tag).
 */
public class TagDialog extends Dialog {

    /** Mehr Treffer zeigt die Liste nicht; ohne Suchbegriff alle Tags nur bis zu dieser Zahl. */
    static final int MAX_HITS = 40;

    private final List<FileNode> nodes;
    private final TagService tagService;
    private final AppUserInfo user;
    private final RecentTags recent = RecentTags.current();

    private List<Tag> allTags;
    private Map<Long, Long> counts = Map.of();

    private final TextField search = new TextField();
    private final Checkbox publicCb = new Checkbox("Neue Tags öffentlich");
    private final FlexLayout assigned = chipRow();
    private final FlexLayout recentRow = chipRow();
    private final VerticalLayout hits = new VerticalLayout();
    private final Button createBtn = new Button();

    public TagDialog(List<FileNode> nodes, TagService tagService, AppUserInfo user, Runnable onClose) {
        this.nodes = List.copyOf(nodes);
        this.tagService = tagService;
        this.user = user;
        setWidth("560px");
        setDraggable(true);
        setHeaderTitle(title());
        Button closeBtn = new Button(VaadinIcon.CLOSE.create(), e -> close());
        closeBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        getHeader().add(closeBtn);
        addOpenedChangeListener(e -> { if (!e.isOpened()) onClose.run(); });

        search.setPlaceholder("Tag suchen oder neu anlegen, z.B. Urlaub/Kreta");
        search.setPrefixComponent(VaadinIcon.SEARCH.create());
        search.setClearButtonVisible(true);
        search.setWidthFull();
        search.setValueChangeMode(ValueChangeMode.EAGER);
        search.addValueChangeListener(e -> showHits());
        search.addKeyDownListener(Key.ENTER, e -> enter());
        search.setAutofocus(true);

        createBtn.addThemeVariants(ButtonVariant.LUMO_SMALL);
        createBtn.addClickListener(e -> createFromSearch());

        hits.setPadding(false);
        hits.setSpacing(false);
        hits.getStyle().set("max-height", "40vh").set("overflow", "auto");

        VerticalLayout content = new VerticalLayout();
        content.setPadding(false);
        content.setSpacing(true);
        Component note = note();
        if (note != null) content.add(note);
        content.add(assigned);
        Component inherited = inherited();
        if (inherited != null) content.add(inherited);
        HorizontalLayout searchRow = new HorizontalLayout(search, publicCb);
        searchRow.setWidthFull();
        searchRow.setDefaultVerticalComponentAlignment(Alignment.CENTER);
        searchRow.expand(search);
        content.add(searchRow, recentRow, createBtn, hits);
        add(content);

        Button done = new Button("Fertig", e -> close());
        done.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        getFooter().add(done);

        reloadTags();
        refresh();
    }

    private String title() {
        if (nodes.size() != 1) return "Tags für " + nodes.size() + " Dateien";
        return "Tags: " + nodes.get(0).getName();
    }

    /** Hinweis bei Ordnern: der Tag gilt für alles darin. */
    private Component note() {
        long folders = nodes.stream().filter(TagDialog::isFolder).count();
        if (folders == 0) return null;
        Span note = new Span(folders == nodes.size() && folders == 1
                ? "Tags an diesem Ordner gelten für alle Dateien darin, auch in Unterordnern."
                : "Tags an Ordnern gelten für alle Dateien darin, auch in Unterordnern.");
        note.getStyle().set("font-size", "0.85em").set("color", "var(--lumo-secondary-text-color)");
        return note;
    }

    /** Bei einer Datei: was sie von ihren Ordnern erbt (nur zur Ansicht). */
    private Component inherited() {
        if (nodes.size() != 1) return null;
        List<Tag> fromFolders = tagService.getInheritedTags(nodes.get(0), user);
        if (fromFolders.isEmpty()) return null;
        FlexLayout row = chipRow();
        row.add(label("Vom Ordner:"));
        fromFolders.forEach(t -> row.add(chip(t.getFullPath(), "var(--lumo-contrast-10pct)", "var(--lumo-body-text-color)")));
        return row;
    }

    private static boolean isFolder(FileNode node) {
        return !(node instanceof ImageFile)
                && ("directory".equals(node.getType()) || "system".equals(node.getType()));
    }

    private void reloadTags() {
        allTags = tagService.getAllTags(user).stream()
                .sorted(Comparator.comparing(Tag::getFullPath, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /** Zählt neu und baut alle Bereiche neu auf. */
    private void refresh() {
        counts = tagService.countTags(nodes);
        showAssigned();
        showRecent();
        showHits();
    }

    private long count(Tag tag) {
        return counts.getOrDefault(tag.getId(), 0L);
    }

    private void showAssigned() {
        assigned.removeAll();
        List<Tag> on = allTags.stream().filter(t -> count(t) > 0).toList();
        if (on.isEmpty()) {
            assigned.add(label(nodes.size() == 1 ? "Noch keine Tags." : "Keine der Dateien hat Tags."));
            return;
        }
        for (Tag tag : on) {
            long n = count(tag);
            boolean partial = n < nodes.size();
            Span text = new Span(tag.getFullPath() + (partial ? "  " + n + "/" + nodes.size() : ""));
            Button remove = new Button(VaadinIcon.CLOSE_SMALL.create(), e -> remove(tag));
            remove.addThemeVariants(ButtonVariant.LUMO_TERTIARY_INLINE, ButtonVariant.LUMO_SMALL);
            remove.getElement().setAttribute("title", partial ? "Bei allen entfernen" : "Entfernen");
            remove.getElement().setAttribute("aria-label", "Tag " + tag.getFullPath() + " entfernen");
            HorizontalLayout c = new HorizontalLayout(text, remove);
            if (partial) {
                Button toAll = new Button("+ alle", e -> add(tag));
                toAll.addThemeVariants(ButtonVariant.LUMO_TERTIARY_INLINE, ButtonVariant.LUMO_SMALL);
                toAll.getElement().setAttribute("title", "Allen " + nodes.size() + " geben");
                c.add(toAll);
            }
            c.setSpacing(false);
            c.setDefaultVerticalComponentAlignment(Alignment.CENTER);
            c.getStyle().set("gap", "4px");
            styleChip(c, partial ? "var(--lumo-contrast-10pct)" : "var(--lumo-primary-color-10pct)",
                    partial ? "var(--lumo-body-text-color)" : "var(--lumo-primary-text-color)");
            assigned.add(c);
        }
    }

    private void showRecent() {
        recentRow.removeAll();
        List<Tag> candidates = recent.from(allTags).stream().filter(t -> count(t) < nodes.size()).toList();
        if (candidates.isEmpty()) {
            recentRow.setVisible(false);
            return;
        }
        recentRow.setVisible(true);
        recentRow.add(label("Zuletzt:"));
        for (Tag tag : candidates) {
            Button b = new Button("+ " + tag.getFullPath(), e -> add(tag));
            b.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_CONTRAST, ButtonVariant.LUMO_TERTIARY);
            recentRow.add(b);
        }
    }

    private void showHits() {
        hits.removeAll();
        String q = search.getValue().strip();
        String needle = q.toLowerCase(Locale.ROOT);
        List<Tag> matching = q.isEmpty() ? allTags
                : allTags.stream()
                        .filter(t -> t.getFullPath().toLowerCase(Locale.ROOT).contains(needle))
                        .sorted(Comparator.comparing((Tag t) -> !t.getName().toLowerCase(Locale.ROOT).startsWith(needle))
                                .thenComparing(Tag::getFullPath, String.CASE_INSENSITIVE_ORDER))
                        .toList();

        boolean exact = allTags.stream().anyMatch(t -> t.getFullPath().equalsIgnoreCase(normalizedPath(q)));
        createBtn.setVisible(!q.isEmpty() && !exact && !normalizedPath(q).isEmpty());
        createBtn.setText("„" + normalizedPath(q) + "“ neu anlegen und zuweisen (Enter)");

        if (q.isEmpty() && allTags.size() > MAX_HITS) {
            hits.add(label(allTags.size() + " Tags – zum Finden oben tippen."));
            return;
        }
        if (matching.isEmpty()) {
            if (allTags.isEmpty()) hits.add(label("Noch keine Tags vorhanden."));
            return;
        }
        matching.stream().limit(MAX_HITS).forEach(tag -> hits.add(hitCheckbox(tag)));
        if (matching.size() > MAX_HITS) {
            hits.add(label("… und " + (matching.size() - MAX_HITS) + " weitere, Suche genauer fassen."));
        }
    }

    private Checkbox hitCheckbox(Tag tag) {
        long n = count(tag);
        Checkbox cb = new Checkbox(tag.getFullPath());
        cb.setValue(n == nodes.size());
        cb.setIndeterminate(n > 0 && n < nodes.size());
        cb.addValueChangeListener(e -> {
            if (!e.isFromClient()) return;
            if (e.getValue()) add(tag);
            else remove(tag);
        });
        return cb;
    }

    /** Enter im Suchfeld: genau passender Tag wird zugewiesen, sonst als neuer Pfad angelegt. */
    private void enter() {
        String path = normalizedPath(search.getValue());
        if (path.isEmpty()) return;
        Optional<Tag> match = allTags.stream().filter(t -> t.getFullPath().equalsIgnoreCase(path)).findFirst();
        if (match.isPresent()) {
            add(match.get());
            search.clear();
        } else {
            createFromSearch();
        }
    }

    private void createFromSearch() {
        String path = normalizedPath(search.getValue());
        if (path.isEmpty()) return;
        Tag parent = null;
        for (String part : path.split("/")) {
            parent = tagService.createTag(part, parent, user, publicCb.getValue());
        }
        reloadTags();
        search.clear();
        add(parent);
        Notification.show("Tag angelegt: " + parent.getFullPath(), 2000, Notification.Position.BOTTOM_START)
                .addThemeVariants(NotificationVariant.LUMO_SUCCESS);
    }

    /** „ Urlaub / Kreta “ → „Urlaub/Kreta“; Backslash trennt wie Schrägstrich. */
    static String normalizedPath(String input) {
        return String.join("/", java.util.Arrays.stream(input.split("[/\\\\]"))
                .map(String::strip)
                .filter(s -> !s.isEmpty())
                .toList());
    }

    private void add(Tag tag) {
        tagService.addTagToAll(nodes, tag);
        recent.used(tag);
        refresh();
    }

    private void remove(Tag tag) {
        tagService.removeTagFromAll(nodes, tag);
        refresh();
    }

    private static FlexLayout chipRow() {
        FlexLayout row = new FlexLayout();
        row.setFlexWrap(FlexWrap.WRAP);
        row.setAlignItems(Alignment.CENTER);
        row.getStyle().set("gap", "6px");
        return row;
    }

    private static Span label(String text) {
        Span s = new Span(text);
        s.getStyle().set("font-size", "0.85em").set("color", "var(--lumo-secondary-text-color)");
        return s;
    }

    private static Span chip(String text, String background, String color) {
        Span s = new Span(text);
        styleChip(s, background, color);
        return s;
    }

    private static void styleChip(Component c, String background, String color) {
        c.getElement().getStyle()
                .set("background", background)
                .set("color", color)
                .set("padding", "2px 8px")
                .set("border-radius", "12px")
                .set("font-size", "0.85em");
    }
}
