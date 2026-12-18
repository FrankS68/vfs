package consulting.segieth.vfs.service;

import java.time.Duration;
import java.time.Instant;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.Notification.Position;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.FlexComponent.Alignment;

import org.springframework.stereotype.Service;

/**
 * Zeigt persistente Prozess-Notifications mit Start, Ende und Laufzeit.
 * Muss aus dem UI-Thread heraus aufgerufen werden (oder via ui.access()).
 */
@Service
public class ProcessLogger {

    public enum ProcessType {
        SCAN("🔍 Scan"),
        OPEN("📂 In VFS öffnen"),
        REFRESH("🔄 Aktualisieren"),
        MOVE("📁 Verschieben"),
        HASH("🔑 Hashes berechnen"),
        THUMBNAIL("🖼 Thumbnails"),
        TRASH("🗑 In Trash"),
        REMOVE("❌ Aus VFS entfernen"),
        AUTOTAG("🏷 Automatisch verschlagworten"),
        AI("✨ KI-Vorschläge"),
        AI_CHECK("🙂 Vor dem Senden prüfen"),
        MERGE("🔗 Einhängen");

        final String label;
        ProcessType(String label) { this.label = label; }
    }

    /**
     * Startet eine Prozess-Notification und gibt ein Handle zurück
     * mit dem der Prozess als abgeschlossen oder fehlgeschlagen markiert werden kann.
     */
    public ProcessHandle start(UI ui, ProcessType type, String location) {
        return start(ui, type, location, null);
    }

    /** Wie {@link #start(UI, ProcessType, String)}, mit Knopf „Stoppen“, solange der Prozess läuft. */
    public ProcessHandle start(UI ui, ProcessType type, String location, Runnable onCancel) {
        Instant startTime = Instant.now();
        ProcessHandle handle = new ProcessHandle(ui, type, location, startTime, onCancel);
        ui.access(handle::showStarted);
        return handle;
    }

    public static class ProcessHandle {
        private final UI ui;
        private final ProcessType type;
        private final String location;
        private final Instant startTime;
        private Notification notification;
        /** Zeile „läuft...“ der offenen Notification; {@link #progress} ersetzt nur ihren Text. */
        private Span runningDetail;
        /** Ab success/error zählt kein Zwischenstand mehr (der käme sonst nach dem Ende an). */
        private volatile boolean finished;
        private final Runnable onCancel;

        ProcessHandle(UI ui, ProcessType type, String location, Instant startTime, Runnable onCancel) {
            this.ui = ui;
            this.type = type;
            this.location = location;
            this.startTime = startTime;
            this.onCancel = onCancel;
        }

        void showStarted() {
            notification = new Notification();
            notification.setPosition(Position.TOP_END);
            notification.setDuration(0); // persistent bis wir sie schließen

            VerticalLayout content = buildContent(
                    "⏳ " + type.label,
                    location,
                    "läuft...",
                    "#666");

            runningDetail = (Span) content.getComponentAt(2);
            if (onCancel != null) {
                Button stop = new Button("Stoppen", VaadinIcon.STOP.create());
                stop.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_TERTIARY);
                stop.addClickListener(e -> {
                    stop.setEnabled(false);
                    stop.setText("Wird gestoppt …");
                    onCancel.run();
                });
                content.add(stop);
            }
            notification.add(content);
            notification.open();
        }

        /** Zwischenstand in der laufenden Notification anzeigen. */
        public void progress(String detail) {
            if (finished) return;
            ui.access(() -> {
                // nur den Text tauschen, die Karte bleibt dieselbe
                if (!finished && runningDetail != null) runningDetail.setText(detail);
            });
        }

        public void success(String result) {
            finishWith("✅ " + type.label, result, NotificationVariant.LUMO_SUCCESS, "#2e7d32", null, null);
        }

        /** Erfolg mit einem Knopf in der Meldung (z. B. „Ansehen“); sie bleibt dann länger stehen. */
        public void success(String result, String actionLabel, Runnable action) {
            finishWith("✅ " + type.label, result, NotificationVariant.LUMO_SUCCESS, "#2e7d32", actionLabel, action);
        }

        public void error(String message) {
            finishWith("❌ " + type.label, message, NotificationVariant.LUMO_ERROR, "#c62828", null, null);
        }

        private void finishWith(String title, String result, NotificationVariant variant, String color,
                                String actionLabel, Runnable action) {
            long ms = Duration.between(startTime, Instant.now()).toMillis();
            String duration = ms < 1000 ? ms + " ms" : String.format("%.1f s", ms / 1000.0);
            finished = true;

            ui.access(() -> {
                if (notification != null) notification.close();

                Notification newNotification = new Notification();
                newNotification.setPosition(Position.TOP_END);
                newNotification.setDuration(action == null ? 6000 : 15000);
                newNotification.addThemeVariants(variant);

                VerticalLayout content = buildContent(title, location, result + "  (" + duration + ")", color);
                if (action != null) {
                    Button go = new Button(actionLabel, e -> {
                        newNotification.close();
                        action.run();
                    });
                    go.addThemeVariants(ButtonVariant.LUMO_SMALL);
                    content.add(go);
                }
                newNotification.add(content);
                newNotification.open();
            });
        }

        private VerticalLayout buildContent(String title, String loc, String detail, String detailColor) {
            Span titleSpan = new Span(title);
            titleSpan.getStyle().set("font-weight", "bold").set("font-size", "0.95em");

            Span locSpan = new Span(shortenPath(loc));
            locSpan.getStyle().set("font-size", "0.8em").set("color", "#555");

            Span detailSpan = new Span(detail);
            detailSpan.getStyle().set("font-size", "0.8em").set("color", detailColor);

            VerticalLayout layout = new VerticalLayout(titleSpan, locSpan, detailSpan);
            layout.setPadding(false);
            layout.setSpacing(false);
            layout.getStyle().set("gap", "2px");
            return layout;
        }

        private String shortenPath(String path) {
            if (path == null || path.length() <= 50) return path;
            // Zeige nur die letzten zwei Segmente
            String[] parts = path.replace("\\", "/").split("/");
            if (parts.length >= 2) {
                return "..." + "/" + parts[parts.length - 2] + "/" + parts[parts.length - 1];
            }
            return "..." + path.substring(path.length() - 47);
        }
    }
}
