package consulting.segieth.vfs.ui.view;

import java.util.List;
import java.util.function.Function;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.textfield.IntegerField;

import consulting.segieth.base.ui.MainLayout;
import consulting.segieth.vfs.ai.AiConfig;
import consulting.segieth.vfs.ai.AiSettings;
import consulting.segieth.vfs.ai.AiSuggestionService;
import consulting.segieth.vfs.service.ProcessLogger;
import consulting.segieth.vfs.service.ProcessLogger.ProcessType;

/**
 * Startet einen Lauf „KI-Vorschläge holen“ aus Baum oder Galerie: erst die
 * Einstellungen (falls noch keine da sind), dann die Rückfrage mit Anzahl und
 * Ziel, dann der Lauf im Hintergrund mit Fortschritt und „Stoppen“.
 */
final class AiRuns {

    private AiRuns() {}

    /** Der Lauf hält nach so vielen Bildern an; der Benutzer kann es in der Rückfrage ändern. */
    static final int DEFAULT_LIMIT = 200;

    /**
     * @param what        wo die Bilder sind, für den Satz „30 Bilder in …“ („„Kreta“ und Unterordnern“, „der Auswahl“)
     * @param label       Zeile in der Fortschrittsmeldung (Ordneradresse, „30 ausgewählte Dateien“)
     * @param candidates  Bild-IDs; {@code true}: auch schon angesehene
     * @param onDone      im UI-Thread, wenn der Lauf vorbei ist (z. B. Knopf „Vorschläge prüfen“ auffrischen)
     */
    static void start(AiSuggestionService service, ProcessLogger processLogger, String userId, String what,
                      String label, Function<Boolean, List<Long>> candidates, Runnable onDone) {
        if (service.isRunning()) {
            Notification.show("Es läuft schon ein KI-Lauf", 3000, Notification.Position.MIDDLE);
            return;
        }
        AiSettings settings = service.settingsFor(userId);
        if (!settings.isComplete()) {
            new AiSettingsDialog(service, userId,
                    () -> start(service, processLogger, userId, what, label, candidates, onDone)).open();
            return;
        }
        confirm(service, processLogger, userId, what, label, candidates, onDone, settings);
    }

    private static void confirm(AiSuggestionService service, ProcessLogger processLogger, String userId, String what,
                                String label, Function<Boolean, List<Long>> candidates, Runnable onDone, AiSettings settings) {
        AiConfig config = settings.toConfig();
        Dialog dialog = new Dialog();
        dialog.setHeaderTitle("KI-Vorschläge holen");
        dialog.setWidth("560px");

        Paragraph count = new Paragraph();
        Checkbox again = new Checkbox("Schon angesehene Bilder noch einmal fragen");
        IntegerField limit = new IntegerField("Höchstens so viele Bilder");
        limit.setMin(1);
        limit.setStepButtonsVisible(true);
        limit.setHelperText("Jedes Bild ist eine Anfrage beim Anbieter; ein weiterer Lauf macht beim Rest weiter.");
        Paragraph where = new Paragraph(config.isLocal()
                ? "Modell " + config.model() + " auf diesem Rechner; die Bilder verlassen ihn nicht."
                : "Verkleinerte Vorschaubilder gehen an " + config.host() + " (Modell " + config.model() + "). "
                        + (settings.isProtectFaces()
                                ? "🙂 Bilder mit Gesichtern bleiben hier – VFS prüft das vorher auf diesem Rechner."
                                : "⚠ Der Gesichtsschutz ist aus: auch Bilder mit Gesichtern gehen hinaus."));
        Paragraph note = new Paragraph("„🙂 Nur prüfen“ zeigt vorher unter „KI-Vorschläge“, welche Bilder gehen "
                + "würden, und sendet nichts. Vergeben wird noch nichts: Die Vorschläge prüfst du danach unter "
                + "„KI-Vorschläge“ im Menü. Gesperrte Ordner und Bilder (🔒), Videos, Musik und Formate, "
                + "die Java nicht lesen kann (z. B. HEIC), werden übersprungen.");
        note.getStyle().set("font-size", "0.85em").set("color", "var(--lumo-secondary-text-color)");

        @SuppressWarnings("unchecked")
        List<Long>[] ids = new List[1];
        Button startBtn = new Button("Starten");
        Runnable recount = () -> {
            ids[0] = candidates.apply(again.getValue());
            int n = ids[0].size();
            count.setText(n == 0
                    ? "In " + what + " gibt es keine Bilder, die die KI noch nicht angesehen hat."
                    : n + (n == 1 ? " Bild" : " Bilder") + " in " + what + (again.getValue() ? "" : ", die die KI noch nicht angesehen hat") + ".");
            limit.setMax(Math.max(1, n));
            limit.setValue(Math.max(1, Math.min(n, DEFAULT_LIMIT)));
            limit.setVisible(n > 1);
            startBtn.setEnabled(n > 0);
        };
        again.addValueChangeListener(e -> recount.run());
        recount.run();

        dialog.add(count, again, limit, where, note);

        startBtn.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        startBtn.addClickListener(e -> {
            int max = limit.getValue() == null ? ids[0].size() : Math.max(1, limit.getValue());
            List<Long> chosen = ids[0].subList(0, Math.min(max, ids[0].size()));
            dialog.close();
            run(service, processLogger, userId, label, List.copyOf(chosen), onDone);
        });
        Button settingsBtn = new Button("Einstellungen …", e -> {
            dialog.close();
            new AiSettingsDialog(service, userId,
                    () -> start(service, processLogger, userId, what, label, candidates, onDone)).open();
        });
        settingsBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        settingsBtn.getStyle().set("margin-right", "auto");
        Button checkBtn = new Button("🙂 Nur prüfen", e -> {
            dialog.close();
            check(service, processLogger, label, List.copyOf(ids[0]), onDone);
        });
        checkBtn.setTooltipText("Sperren und Gesichter auf diesem Rechner prüfen, nichts senden; "
                + "danach zeigt „KI-Vorschläge“, welche Bilder an die KI gehen würden");
        checkBtn.setEnabled(!ids[0].isEmpty());
        again.addValueChangeListener(e -> checkBtn.setEnabled(!ids[0].isEmpty()));
        dialog.getFooter().add(settingsBtn, new Button("Abbrechen", e -> dialog.close()), checkBtn, startBtn);
        dialog.open();
    }

    /** „Nur prüfen“: Sperren und Gesichter feststellen, nichts senden. */
    private static void check(AiSuggestionService service, ProcessLogger processLogger, String label,
                              List<Long> ids, Runnable onDone) {
        UI ui = UI.getCurrent();
        ProcessLogger.ProcessHandle handle = processLogger.start(ui, ProcessType.AI_CHECK, label, service::cancel);
        Thread thread = new Thread(() -> {
            try {
                AiSuggestionService.CheckResult result = service.check(ids, handle::progress);
                if (result.abortReason() != null && result.checked() == 0
                        && !AiSuggestionService.STOPPED.equals(result.abortReason())) {
                    handle.error(result.summary());
                } else {
                    handle.success(result.summary(), "Ergebnis ansehen", () -> ui.navigate(SuggestionReviewView.class,
                            SuggestionReviewView.show(SuggestionReviewView.WOULD_SEND)));
                }
            } catch (Exception e) {
                handle.error(e.getMessage());
            } finally {
                ui.access(onDone::run);
            }
        }, "vfs-ai-check");
        thread.setDaemon(true);
        thread.start();
    }

    private static void run(AiSuggestionService service, ProcessLogger processLogger, String userId, String label,
                            List<Long> ids, Runnable onDone) {
        UI ui = UI.getCurrent();
        ProcessLogger.ProcessHandle handle = processLogger.start(ui, ProcessType.AI, label, service::cancel);
        Thread thread = new Thread(() -> {
            try {
                AiSuggestionService.RunResult result = service.suggest(ids, userId, handle::progress);
                boolean failed = result.abortReason() != null && result.asked() == 0
                        && !AiSuggestionService.STOPPED.equals(result.abortReason());
                if (failed) handle.error(result.summary());
                else if (result.faces() > 0) handle.success(result.summary(), "🙂 Zurückgehaltene ansehen", () ->
                        ui.navigate(SuggestionReviewView.class, SuggestionReviewView.show(SuggestionReviewView.FACES)));
                else if (result.suggestions() > 0) handle.success(result.summary(), "Vorschläge prüfen", () ->
                        ui.navigate(SuggestionReviewView.class));
                else handle.success(result.summary());
            } catch (Exception e) {
                handle.error(e.getMessage());
            } finally {
                ui.access(() -> {
                    onDone.run();
                    MainLayout.refreshBadges(ui);
                });
            }
        }, "vfs-ai-suggest");
        thread.setDaemon(true);
        thread.start();
    }
}
