package consulting.segieth.vfs.ui.view;

import java.io.File;
import java.util.List;
import java.util.Map;

import com.vaadin.flow.component.Key;
import com.vaadin.flow.component.Shortcuts;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Image;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.FlexComponent.Alignment;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;

import consulting.segieth.vfs.domain.ImageFile;

/**
 * Einzelbild in der Seite „KI-Vorschläge“: ein Bild groß, mit ← → durch die Kacheln blättern
 * und mit Leertaste (oder dem Knopf) das Häkchen der Kachel setzen oder nehmen.
 */
final class ReviewImageDialog {

    private ReviewImageDialog() {
    }

    /**
     * @param images  die Bilder in der Reihenfolge der Kacheln
     * @param start   welches zuerst
     * @param checks  Häkchen der Kacheln nach Bild-Id; der Dialog schaltet genau diese um
     * @param onText  Knopftext, wenn angehakt (z. B. „✓ bekommt den Tag“)
     * @param offText Knopftext, wenn nicht angehakt
     */
    static void open(List<ImageFile> images, int start, Map<Long, Checkbox> checks, String onText, String offText) {
        int[] idx = { Math.max(0, Math.min(start, images.size() - 1)) };

        Dialog dialog = new Dialog();
        dialog.setWidth("90vw");
        dialog.setHeight("90vh");
        dialog.setDraggable(true);
        dialog.setResizable(true);

        Image full = new Image();
        full.setMaxWidth("100%");
        full.setMaxHeight("calc(90vh - 150px)");
        full.getStyle().set("object-fit", "contain").set("display", "block").set("margin", "auto");
        Div wrapper = new Div(full);
        wrapper.setWidthFull();
        wrapper.getStyle().set("text-align", "center");

        Span title = new Span();
        title.getStyle().set("font-weight", "bold").set("font-size", "1.1em");
        Span counter = new Span();
        counter.getStyle().set("color", "var(--lumo-secondary-text-color)").set("font-size", "0.85em");
        Span address = new Span();
        address.getStyle().set("font-size", "0.8em").set("color", "var(--lumo-secondary-text-color)")
                .set("overflow-wrap", "anywhere");

        Button prev = new Button(new Icon(VaadinIcon.ARROW_LEFT));
        prev.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        prev.getElement().setAttribute("aria-label", "Vorheriges Bild");
        prev.addClickShortcut(Key.ARROW_LEFT).listenOn(dialog);
        Button next = new Button(new Icon(VaadinIcon.ARROW_RIGHT));
        next.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        next.getElement().setAttribute("aria-label", "Nächstes Bild");
        next.addClickShortcut(Key.ARROW_RIGHT).listenOn(dialog);
        Button close = new Button(new Icon(VaadinIcon.CLOSE), e -> dialog.close());
        close.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        close.getElement().setAttribute("aria-label", "Schließen");

        HorizontalLayout header = new HorizontalLayout(prev, title, counter, next, close);
        header.setWidthFull();
        header.setDefaultVerticalComponentAlignment(Alignment.CENTER);
        header.expand(title);

        Button toggle = new Button();
        Span keys = new Span("Leertaste: Häkchen umschalten · ← →: blättern");
        keys.getStyle().set("font-size", "0.8em").set("color", "var(--lumo-secondary-text-color)");
        HorizontalLayout footer = new HorizontalLayout(toggle, keys);
        footer.setDefaultVerticalComponentAlignment(Alignment.CENTER);

        VerticalLayout content = new VerticalLayout(header, wrapper, address, footer);
        content.setSizeFull();
        content.setPadding(false);
        content.setSpacing(false);
        content.expand(wrapper);
        dialog.add(content);

        Runnable showCheck = () -> {
            Checkbox cb = checks.get(images.get(idx[0]).getId());
            boolean on = cb != null && cb.getValue();
            toggle.setText(on ? onText : offText);
            toggle.removeThemeVariants(ButtonVariant.LUMO_PRIMARY, ButtonVariant.LUMO_CONTRAST);
            toggle.addThemeVariants(on ? ButtonVariant.LUMO_PRIMARY : ButtonVariant.LUMO_CONTRAST);
            full.getStyle().set("opacity", on ? "1" : "0.6");
        };
        Runnable flip = () -> {
            Checkbox cb = checks.get(images.get(idx[0]).getId());
            if (cb != null) cb.setValue(!cb.getValue());
            showCheck.run();
        };
        toggle.addClickListener(e -> flip.run());
        Shortcuts.addShortcutListener(dialog, flip::run, Key.SPACE).listenOn(dialog);

        Runnable load = () -> {
            ImageFile current = images.get(idx[0]);
            title.setText(current.getName());
            counter.setText((idx[0] + 1) + " / " + images.size());
            address.setText(current.getAddress());
            prev.setEnabled(idx[0] > 0);
            next.setEnabled(idx[0] < images.size() - 1);
            full.setAlt(current.getName());
            if (current.hasThumbnail()) full.setSrc(ImageSources.thumbnail(current)); else full.setSrc("icons/icon.png");
            if (current.isPicture()) {
                // Original nachladen; die Platte kann langsam sein
                UI ui = UI.getCurrent();
                new Thread(() -> {
                    try {
                        File file = current.getPath().toFile();
                        if (file.exists() && file.canRead()) {
                            ui.access(() -> {
                                if (images.get(idx[0]) == current) full.setSrc(ImageSources.original(file));
                            });
                        }
                    } catch (Exception ignored) {
                        // dann bleibt das Thumbnail
                    }
                }).start();
            }
            showCheck.run();
        };
        prev.addClickListener(e -> { if (idx[0] > 0) { idx[0]--; load.run(); } });
        next.addClickListener(e -> { if (idx[0] < images.size() - 1) { idx[0]++; load.run(); } });

        load.run();
        dialog.open();
    }
}
