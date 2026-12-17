package consulting.segieth.vfs.ui.view;

import java.util.function.Consumer;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.ListItem;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.UnorderedList;

import consulting.segieth.vfs.domain.FileNode;
import consulting.segieth.vfs.domain.ImageFile;

/**
 * Rückfrage vor der automatischen Verschlagwortung: was passiert, und ob die
 * neuen Tags privat oder öffentlich sein sollen.
 */
class AutoTagDialog extends Dialog {

    /** @param onStart bekommt {@code true}, wenn die Tags öffentlich sein sollen */
    AutoTagDialog(FileNode target, Consumer<Boolean> onStart) {
        setHeaderTitle("Automatisch verschlagworten");
        setWidth("560px");

        boolean single = target instanceof ImageFile;
        Paragraph intro = new Paragraph(single
                ? "„" + target.getName() + "“ bekommt Tags aus seinen Metadaten:"
                : "Alle Bilder, Videos und Musikstücke in „" + target.getName()
                        + "“ und allen Unterordnern bekommen Tags aus ihren Metadaten:");

        UnorderedList what = new UnorderedList(
                new ListItem("Datum/Jahr/Monat: Aufnahmedatum, sonst Datum im Datei- oder Ordnernamen"),
                new ListItem("Ort/Land/Ort: aus den GPS-Daten (nächster Ort im Umkreis von 25 km)"),
                new ListItem("Kamera: Hersteller und Modell"),
                new ListItem("Ordner: die Ordnernamen (ohne Datum und ohne Namen wie „DCIM“)"),
                new ListItem("Stichwort: was Lightroom, Windows-Explorer & Co. schon eingetragen haben"),
                new ListItem("Musik: Interpret, Album und Genre"));

        Paragraph note = new Paragraph(single ? "Vorhandene Tags bleiben erhalten."
                : "Unterordner, die VFS noch nicht kennt, werden dabei eingelesen. Vorhandene Tags "
                        + "bleiben erhalten; ein zweiter Lauf vergibt nichts doppelt.");
        note.getStyle().set("color", "var(--lumo-secondary-text-color)");

        Checkbox publicTags = new Checkbox("Neue Tags öffentlich (für alle sichtbar)");

        add(intro, what, note, publicTags);

        Button start = new Button("Starten", e -> {
            close();
            onStart.accept(publicTags.getValue());
        });
        start.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        Button cancel = new Button("Abbrechen", e -> close());
        getFooter().add(cancel, start);
    }
}
