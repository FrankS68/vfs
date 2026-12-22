package consulting.segieth.feedback;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

import consulting.segieth.feedback.VikunjaClient.Target;
import consulting.segieth.feedback.VikunjaClient.Task;
import consulting.segieth.feedback.VikunjaClient.TaskState;
import consulting.segieth.feedback.VikunjaClient.VikunjaException;

/**
 * „Das ist doof“: Wünsche der Benutzer als Aufgabe in Vikunja ablegen. Die Verbindung
 * trägt ein Admin unter Administration ein; der Token bleibt in der lokalen Datenbank.
 */
@Service
public class WishService {

    /** Vikunja schneidet lange Titel nicht ab, die Liste wird aber unlesbar. */
    static final int TITLE_LENGTH = 80;

    private final VikunjaSettingsRepository repository;
    private final WishRepository wishes;
    private final VikunjaClient client;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public WishService(VikunjaSettingsRepository repository, WishRepository wishes, VikunjaClient client) {
        this(repository, wishes, client, Clock.systemDefaultZone());
    }

    WishService(VikunjaSettingsRepository repository, WishRepository wishes, VikunjaClient client, Clock clock) {
        this.repository = repository;
        this.wishes = wishes;
        this.client = client;
        this.clock = clock;
    }

    /**
     * Woher der Wunsch kommt: Seite, Benutzer (Kennung {@code null} ohne Anmeldung, Name),
     * VFS-Version.
     */
    public record Context(String page, @Nullable String userId, String user, String version) {}

    @Transactional(readOnly = true)
    public VikunjaSettings settings() {
        return repository.findById(VikunjaSettings.ID).orElseGet(VikunjaSettings::new);
    }

    @Transactional(readOnly = true)
    public boolean isConfigured() {
        return settings().isComplete();
    }

    /** Speichert Adresse und Projekt; ein neuer Token nur, wenn einer eingegeben wurde. */
    @Transactional
    public VikunjaSettings save(String baseUrl, @Nullable Long projectId, @Nullable String newToken) {
        VikunjaSettings s = settings();
        s.setBaseUrl(baseUrl);
        s.setProjectId(projectId);
        if (newToken != null && !newToken.isBlank()) s.setApiToken(newToken.strip());
        return repository.save(s);
    }

    @Transactional
    public void forgetToken() {
        VikunjaSettings s = settings();
        s.setApiToken(null);
        repository.save(s);
    }

    /**
     * Prüft die Verbindung mit den eingegebenen Werten; ohne neuen Token mit dem gespeicherten.
     * Liefert den Namen des Projekts.
     */
    public String test(String baseUrl, @Nullable Long projectId, @Nullable String newToken) {
        if (projectId == null || projectId <= 0) throw new VikunjaException("Bitte die Nummer des Projekts eintragen.");
        String token = newToken != null && !newToken.isBlank() ? newToken.strip() : settings().target().token();
        return client.projectTitle(new Target(baseUrl, projectId, token));
    }

    /** Legt den Wunsch als Aufgabe an. */
    public Task submit(String text, Context context) {
        if (text == null || text.isBlank()) throw new VikunjaException("Bitte kurz aufschreiben, was doof ist.");
        VikunjaSettings s = settings();
        if (!s.isComplete()) {
            throw new VikunjaException("Vikunja ist noch nicht eingerichtet. Ein Admin trägt es unter "
                    + "„⚙ Administration“ → „💡 Wünsche (Vikunja)“ ein.");
        }
        String title = title(text);
        Task task = client.createTask(s.target(), title, description(text, context));
        wishes.save(new Wish(context.userId(), context.user(), title, text.strip(), task, clock.instant()));
        return task;
    }

    /** Die Wünsche eines Benutzers, neueste zuerst; mit {@code all} die aller Benutzer. */
    @Transactional(readOnly = true)
    public List<Wish> wishes(String userId, boolean all) {
        return all ? wishes.findAllByOrderByCreatedAtDesc() : wishes.findByUserIdOrderByCreatedAtDesc(userId);
    }

    /**
     * Stand der Aufgaben in Vikunja, je Aufgaben-Nummer. Wirft {@link VikunjaException}, wenn Vikunja
     * nicht eingerichtet, nicht erreichbar oder der Token ohne das Recht dafür ist.
     */
    public Map<Long, TaskState> states(List<Wish> list) {
        VikunjaSettings s = settings();
        if (!s.isComplete()) throw new VikunjaException("Vikunja ist nicht eingerichtet, der Stand fehlt.");
        Map<Long, TaskState> states = new LinkedHashMap<>();
        if (list.isEmpty()) return states;
        client.checkToken(s.target());
        for (Wish w : list) {
            states.computeIfAbsent(w.getTaskId(), id -> client.taskState(s.target(), id));
        }
        return states;
    }

    private static final java.util.regex.Pattern PROJECT_LINK =
            java.util.regex.Pattern.compile("^(.*?)/projects/(\\d+)(?:[/?#].*)?$");

    /**
     * Projekt-Nummer aus der Eingabe: {@code 15} oder die Adresse aus Vikunja
     * ({@code http://…/projects/15/61}: 15 ist das Projekt, 61 nur die Ansicht). Sonst {@code null}.
     */
    static @Nullable Long projectId(@Nullable String input) {
        if (input == null) return null;
        String in = input.strip();
        var m = PROJECT_LINK.matcher(in);
        String digits = m.matches() ? m.group(2) : in;
        if (!digits.matches("\\d{1,18}")) return null;
        long id = Long.parseLong(digits);
        return id > 0 ? id : null;
    }

    /** Adresse von Vikunja aus der Adresse eines Projekts, sonst {@code null}. */
    static @Nullable String baseUrl(@Nullable String projectLink) {
        if (projectLink == null) return null;
        var m = PROJECT_LINK.matcher(projectLink.strip());
        return m.matches() && m.group(1).matches("https?://.+") ? m.group(1) : null;
    }

    /** Erste Zeile, höchstens {@value #TITLE_LENGTH} Zeichen, mit „…“ gekürzt. */
    static String title(String text) {
        String first = text.strip().lines().findFirst().orElse("").strip();
        if (first.length() <= TITLE_LENGTH) return first;
        int cut = first.lastIndexOf(' ', TITLE_LENGTH - 1);
        return first.substring(0, cut > TITLE_LENGTH / 2 ? cut : TITLE_LENGTH - 1).strip() + "…";
    }

    /** Der ganze Text als HTML (Vikunja zeigt die Beschreibung als HTML), darunter woher er kommt. */
    static String description(String text, Context context) {
        StringBuilder html = new StringBuilder();
        for (String paragraph : text.strip().split("\\n\\s*\\n")) {
            html.append("<p>").append(HtmlUtils.htmlEscape(paragraph.strip()).replace("\n", "<br>")).append("</p>");
        }
        html.append("<hr><p><em>Aus VFS – „Das ist doof“</em><br>")
                .append("Seite: ").append(HtmlUtils.htmlEscape(context.page())).append("<br>")
                .append("Von: ").append(HtmlUtils.htmlEscape(context.user())).append("<br>")
                .append("Version: ").append(HtmlUtils.htmlEscape(context.version())).append("</p>");
        return html.toString();
    }
}
