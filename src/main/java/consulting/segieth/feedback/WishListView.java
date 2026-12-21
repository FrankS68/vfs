package consulting.segieth.feedback;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.Anchor;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

import consulting.segieth.admin.AdminView;
import consulting.segieth.feedback.VikunjaClient.TaskState;
import consulting.segieth.feedback.VikunjaClient.VikunjaException;
import de.witchcafe.auth.CurrentUser;
import jakarta.annotation.security.PermitAll;

/**
 * „Meine Wünsche“ (Menü, angemeldet): was man mit „👎 Das ist doof“ abgeschickt hat, mit Link nach
 * Vikunja und dem Stand von dort. Admins können die Wünsche aller sehen.
 */
@Route(WishListView.ROUTE)
@PageTitle("Meine Wünsche")
@PermitAll
public class WishListView extends VerticalLayout {

    public static final String ROUTE = "wuensche";

    static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", Locale.GERMANY);

    private final WishService service;
    private final String userId;
    private final boolean admin;
    final Grid<Wish> grid = new Grid<>();
    final Checkbox all = new Checkbox("Wünsche aller Benutzer");
    final Paragraph note = new Paragraph();
    private final Grid.Column<Wish> fromColumn;
    /** Stand aus Vikunja; leer, solange er geladen wird oder nicht zu haben ist. */
    private Map<Long, TaskState> states = new HashMap<>();
    private boolean statesLoaded;
    private List<Wish> shown = List.of();

    public WishListView(WishService service, CurrentUser currentUser) {
        this.service = service;
        this.userId = currentUser.require().getUserId().toString();
        this.admin = AdminView.isAdmin();
        setSizeFull();

        Paragraph intro = new Paragraph("Was du mit „👎 Das ist doof“ (oben rechts) abgeschickt hast. "
                + "Der Text steht in Vikunja; ein Klick auf die Nummer öffnet ihn dort.");
        intro.getStyle().set("color", "var(--lumo-secondary-text-color)").set("margin-top", "0");

        grid.addThemeVariants(GridVariant.LUMO_ROW_STRIPES);
        grid.setSizeFull();
        ZoneId zone = ZoneId.systemDefault();
        grid.addColumn(w -> DATE.format(w.getCreatedAt().atZone(zone))).setHeader("Datum")
                .setAutoWidth(true).setFlexGrow(0);
        grid.addColumn(Wish::getTitle).setHeader("Wunsch").setFlexGrow(1);
        fromColumn = grid.addColumn(w -> w.getUserName() == null ? "" : w.getUserName()).setHeader("Von")
                .setAutoWidth(true).setFlexGrow(0);
        // feste Breite: der Stand kommt erst nach dem Aufbau der Tabelle
        grid.addComponentColumn(this::state).setHeader("Stand").setWidth("140px").setFlexGrow(0);
        grid.addComponentColumn(w -> {
            Anchor a = new Anchor(w.getUrl(), w.getIdentifier() == null ? "öffnen" : w.getIdentifier());
            a.setTarget("_blank");
            a.getElement().setAttribute("title", "In Vikunja öffnen");
            return a;
        }).setHeader("Vikunja").setAutoWidth(true).setFlexGrow(0);

        all.setVisible(admin);
        all.setValue(admin);
        all.addValueChangeListener(e -> show());

        note.getStyle().set("color", "var(--lumo-secondary-text-color)").set("font-size", "0.9em").set("margin", "0");
        note.setVisible(false);

        add(new H2("Meine Wünsche"), intro, all, note, grid);
        show();
    }

    @Override
    protected void onAttach(AttachEvent attachEvent) {
        super.onAttach(attachEvent);
        loadStates(attachEvent.getUI());
    }

    private void show() {
        shown = service.wishes(userId, admin && all.getValue());
        fromColumn.setVisible(admin && all.getValue());
        grid.setItems(shown);
        if (shown.isEmpty()) {
            note.setText("Noch keine Wünsche. Was stört oder fehlt? Oben rechts „👎 Das ist doof“.");
            note.setVisible(true);
        }
    }

    /** Stand aus Vikunja im Hintergrund holen; die Liste steht schon. */
    private void loadStates(UI ui) {
        List<Wish> list = service.wishes(userId, admin);
        if (list.isEmpty()) return;
        CompletableFuture.runAsync(() -> {
            try {
                Map<Long, TaskState> loaded = service.states(list);
                ui.access(() -> showStates(loaded, null));
            } catch (VikunjaException e) {
                ui.access(() -> showStates(Map.of(), e.getMessage()));
            } catch (RuntimeException e) {
                ui.access(() -> showStates(Map.of(), "Stand aus Vikunja nicht zu haben."));
            }
        });
    }

    void showStates(Map<Long, TaskState> loaded, String problem) {
        states = new HashMap<>(loaded);
        statesLoaded = true;
        if (problem != null) {
            note.setText("Stand fehlt: " + problem);
            note.setVisible(true);
        }
        grid.getDataProvider().refreshAll();
    }

    private Span state(Wish w) {
        TaskState s = states.get(w.getTaskId());
        Span span = new Span(s == null ? (statesLoaded ? "–" : "…") : switch (s) {
            case OPEN -> "offen";
            case DONE -> "✅ erledigt";
            case GONE -> "gelöscht";
        });
        if (s != null) {
            span.getElement().getThemeList().add("badge small pill " + switch (s) {
                case OPEN -> "contrast";
                case DONE -> "success";
                case GONE -> "error";
            });
        }
        return span;
    }

    /** Für Tests. */
    List<Wish> shown() {
        return shown;
    }
}
