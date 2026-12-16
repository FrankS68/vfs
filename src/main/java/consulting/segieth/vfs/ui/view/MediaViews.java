package consulting.segieth.vfs.ui.view;

import java.io.File;
import java.util.function.Consumer;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Image;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.dom.Element;

import consulting.segieth.vfs.domain.ImageFile;
import consulting.segieth.vfs.domain.MediaKind;

/**
 * Darstellung von Videos und Musik in Galerie und Triage: Kachel und Player.
 * Ohne ffmpeg: das Vorschaubild eines Videos rendert der Browser selbst aus
 * den ersten Sekunden; Formate, die er nicht kann, zeigen nur ein Symbol.
 */
final class MediaViews {

    private MediaViews() {
    }

    /**
     * Vorschau für eine Galerie-Kachel ({@code width} × {@code height}).
     * Bilder: Thumbnail; Videos: erstes Bild mit ▶; Musik und Unabspielbares: Symbol.
     */
    static Component tile(ImageFile file, String width, String height) {
        if (file.isPicture()) {
            Image img = file.hasThumbnail()
                    ? new Image(ImageSources.thumbnail(file), file.getName())
                    : new Image("icons/icon.png", file.getName());
            img.setWidth(width);
            img.setHeight(height);
            img.getStyle().set("object-fit", "cover").set("display", "block");
            return img;
        }
        Div box = new Div();
        box.setWidth(width);
        box.setHeight(height);
        box.getStyle()
                .set("position", "relative")
                .set("display", "flex")
                .set("align-items", "center")
                .set("justify-content", "center")
                .set("overflow", "hidden")
                .set("background", file.isVideo() ? "#111" : "linear-gradient(135deg, #3b4b72, #7a4f8a)");
        box.getElement().setAttribute("data-media", file.getType());

        boolean playable = MediaKind.playableInBrowser(file.getName());
        if (file.isVideo() && playable) {
            Element video = new Element("video");
            video.setAttribute("src", MediaStream.of(file.getPath().toFile()));
            video.setAttribute("preload", "metadata");
            video.setAttribute("muted", true);
            video.setAttribute("playsinline", true);
            video.getStyle()
                    .set("width", "100%")
                    .set("height", "100%")
                    .set("object-fit", "cover")
                    .set("pointer-events", "none");
            // Nicht das oft schwarze allererste Bild: eine Sekunde hinein springen.
            video.executeJs("this.addEventListener('loadedmetadata', () => {"
                    + " if (this.duration > 2) this.currentTime = 1; }, { once: true });");
            box.getElement().appendChild(video);
            box.add(badge("▶", "2.2em"));
        } else {
            Span symbol = new Span(file.isVideo() ? "🎬" : "🎵");
            symbol.getStyle().set("font-size", "3.5em").set("color", "white");
            box.add(symbol);
            if (!playable) {
                Span hint = new Span("nur extern abspielbar");
                hint.getStyle()
                        .set("position", "absolute").set("bottom", "6px").set("left", "0").set("right", "0")
                        .set("text-align", "center").set("font-size", "0.7em").set("color", "#ddd");
                box.add(hint);
            }
        }
        return box;
    }

    private static Span badge(String text, String size) {
        Span badge = new Span(text);
        badge.getStyle()
                .set("position", "absolute")
                .set("font-size", size)
                .set("color", "white")
                .set("text-shadow", "0 0 6px rgba(0,0,0,0.8)")
                .set("pointer-events", "none");
        return badge;
    }

    /**
     * Player für den Anzeige-Dialog bzw. die Triage. {@code openExternally} ist
     * {@code null}, wenn der Server nicht auf dem Rechner des Browsers läuft
     * (dann gibt es keinen Knopf für das Standardprogramm).
     */
    static Component player(ImageFile file, String maxHeight, Consumer<File> openExternally) {
        Div box = new Div();
        box.setWidthFull();
        box.getStyle()
                .set("display", "flex")
                .set("flex-direction", "column")
                .set("align-items", "center")
                .set("gap", "12px");

        File source = file.getPath().toFile();
        boolean playable = MediaKind.playableInBrowser(file.getName());
        if (!source.isFile()) {
            box.add(message("Datei nicht gefunden: " + file.getAddress()));
        } else if (playable) {
            if (file.isAudio()) {
                Span note = new Span("🎵");
                note.getStyle().set("font-size", "6em");
                box.add(note);
            }
            Element media = new Element(file.isVideo() ? "video" : "audio");
            media.setAttribute("src", MediaStream.of(source));
            media.setAttribute("controls", true);
            media.setAttribute("autoplay", true);
            media.setAttribute("preload", "auto");
            if (file.isVideo()) {
                media.getStyle().set("max-width", "100%").set("max-height", maxHeight).set("background", "#000");
            } else {
                media.getStyle().set("width", "min(600px, 100%)");
            }
            box.getElement().appendChild(media);
        } else {
            Span symbol = new Span(file.isVideo() ? "🎬" : "🎵");
            symbol.getStyle().set("font-size", "6em");
            box.add(symbol, message("Dieses Format kann der Browser nicht abspielen."));
        }

        if (openExternally != null && source.isFile()) {
            Button external = new Button(file.isVideo() ? "Im Video-Player öffnen" : "Im Musik-Player öffnen",
                    e -> openExternally.accept(source));
            external.addThemeVariants(playable ? ButtonVariant.LUMO_TERTIARY : ButtonVariant.LUMO_PRIMARY);
            box.add(external);
        }
        return box;
    }

    private static Span message(String text) {
        Span span = new Span(text);
        span.getStyle().set("color", "var(--lumo-secondary-text-color)");
        return span;
    }
}
