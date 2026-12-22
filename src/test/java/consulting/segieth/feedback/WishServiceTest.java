package consulting.segieth.feedback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import consulting.segieth.feedback.VikunjaClient.Target;
import consulting.segieth.feedback.VikunjaClient.Task;
import consulting.segieth.feedback.VikunjaClient.VikunjaException;

/** „Das ist doof“: Einstellungen in der DB, Token nie sichtbar, Wunsch als Aufgabe. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
class WishServiceTest {

    @Autowired VikunjaSettingsRepository repository;
    @Autowired WishRepository wishRepository;

    /** Merkt sich, was an Vikunja ginge. */
    static class FakeClient extends VikunjaClient {
        final List<Object[]> calls = new ArrayList<>();

        @Override
        public Task createTask(Target target, String title, String description) {
            calls.add(new Object[] {target, title, description});
            return new Task(5, "#5", target.baseUrl() + "/tasks/5");
        }

        final java.util.Map<Long, VikunjaClient.TaskState> states = new java.util.HashMap<>();
        int tokenChecks;

        @Override
        void checkToken(Target target) {
            tokenChecks++;
        }

        @Override
        public VikunjaClient.TaskState taskState(Target target, long taskId) {
            return states.getOrDefault(taskId, VikunjaClient.TaskState.OPEN);
        }

        @Override
        public String projectTitle(Target target) {
            calls.add(new Object[] {target});
            return "Wünsche";
        }
    }

    @AfterEach
    void aufraeumen() {
        repository.deleteAll();
        wishRepository.deleteAll();
    }

    @Test
    void einrichtenUndAbschicken() {
        FakeClient client = new FakeClient();
        WishService wishes = new WishService(repository, wishRepository, client);
        WishService.Context ctx = new WishService.Context("/gallery?folder=a", "u1", "Frank", "1.2.0");

        assertFalse(wishes.isConfigured());
        assertTrue(assertThrows(VikunjaException.class, () -> wishes.submit("x", ctx)).getMessage()
                .contains("noch nicht eingerichtet"));

        wishes.save(" https://v.fritz.box ", 3L, " tok ");
        assertTrue(wishes.isConfigured());
        assertTrue(wishes.settings().hasApiToken());
        assertFalse(wishes.settings().toString().contains("tok "), "Token nie im toString");

        // ohne neuen Token bleibt der alte
        wishes.save("https://v.fritz.box", 4L, "");
        assertEquals(4L, wishes.settings().getProjectId());
        assertTrue(wishes.settings().hasApiToken());

        assertEquals("Wünsche", wishes.test("https://v.fritz.box", 4L, null));
        assertEquals("tok", ((Target) client.calls.get(0)[0]).token(), "Test mit dem gespeicherten Token");

        Task task = wishes.submit("Sortieren nach Datum\n\nIn der <Gallery> fehlt das.", ctx);
        assertEquals("#5", task.identifier());
        Object[] call = client.calls.get(1);
        assertEquals(new Target("https://v.fritz.box", 4, "tok"), call[0]);
        assertEquals("Sortieren nach Datum", call[1]);
        String html = (String) call[2];
        assertTrue(html.startsWith("<p>Sortieren nach Datum</p><p>In der &lt;Gallery&gt; fehlt das.</p>"), html);
        assertTrue(html.contains("Seite: /gallery?folder=a"), html);
        assertTrue(html.contains("Von: Frank"));
        assertTrue(html.contains("Version: 1.2.0"));

        assertTrue(assertThrows(VikunjaException.class, () -> wishes.submit("  ", ctx)).getMessage().contains("aufschreiben"));

        wishes.forgetToken();
        assertFalse(wishes.isConfigured());
    }

    @Test
    void projektAusAdresse() {
        assertEquals(15L, WishService.projectId("http://192.168.178.64:3456/projects/15/61"));
        assertEquals(15L, WishService.projectId(" 15 "));
        assertEquals(15L, WishService.projectId("https://v.fritz.box/projects/15"));
        assertEquals(15L, WishService.projectId("https://v.fritz.box/projects/15?x=1"));
        assertEquals(null, WishService.projectId("abc"));
        assertEquals(null, WishService.projectId("0"));
        assertEquals(null, WishService.projectId(""));
        assertEquals("http://192.168.178.64:3456", WishService.baseUrl("http://192.168.178.64:3456/projects/15/61"));
        assertEquals("https://v.fritz.box/vikunja", WishService.baseUrl("https://v.fritz.box/vikunja/projects/15"));
        assertEquals(null, WishService.baseUrl("15"));
    }

    @Test
    void panelNimmtProjektAdresse() {
        VikunjaPanel panel = new VikunjaPanel(new WishService(repository, wishRepository, new FakeClient()));
        panel.project.setValue("http://192.168.178.64:3456/projects/15/61");
        assertEquals("15", panel.project.getValue());
        assertEquals("http://192.168.178.64:3456", panel.url.getValue());
        assertEquals("new-password", panel.token.getElement().getAttribute("autocomplete"));
    }

    /** Abgeschickte Wünsche merkt sich VFS; „Meine Wünsche“ zeigt sie mit dem Stand aus Vikunja. */
    @Test
    void meineWuensche() {
        FakeClient client = new FakeClient();
        java.time.Instant t0 = java.time.Instant.parse("2026-12-20T10:00:00Z");
        WishService wishes = new WishService(repository, wishRepository, client,
                java.time.Clock.fixed(t0, java.time.ZoneOffset.UTC));
        assertThrows(VikunjaException.class, () -> new WishService(repository, wishRepository, client)
                .states(List.of()), "nur wenn eingerichtet");
        wishes.save("https://v.fritz.box", 15L, "tk_x");

        wishes.submit("Sortieren nach Datum\n\nAm liebsten neueste zuerst.  ",
                new WishService.Context("/gallery", "u1", "Frank", "1"));
        wishes.submit("Dunkles Design", new WishService.Context("/", "u2", "Anna", "1"));
        wishes.submit("Ohne Login", new WishService.Context("/", null, "nicht angemeldet", "1"));

        List<Wish> mine = wishes.wishes("u1", false);
        assertEquals(1, mine.size());
        Wish w = mine.get(0);
        assertEquals("Sortieren nach Datum", w.getTitle());
        assertEquals("Sortieren nach Datum\n\nAm liebsten neueste zuerst.", w.getText(), "ganzer Text gemerkt");
        assertEquals("Frank", w.getUserName());
        assertEquals(5, w.getTaskId());
        assertEquals("#5", w.getIdentifier());
        assertEquals("https://v.fritz.box/tasks/5", w.getUrl());
        assertEquals(t0, w.getCreatedAt());
        assertEquals(3, wishes.wishes("u1", true).size(), "Admin: alle, auch ohne Login");

        client.states.put(5L, VikunjaClient.TaskState.DONE);
        assertEquals(java.util.Map.of(5L, VikunjaClient.TaskState.DONE), wishes.states(mine));
        assertEquals(1, client.tokenChecks, "Token einmal prüfen, dann je Aufgabe");
    }

    @Test
    void alterWunschOhneTextZeigtDenTitel() {
        Wish alt = new Wish("u1", "Frank", "Kurz", null, new VikunjaClient.Task(3, "#3", "https://v/tasks/3"),
                java.time.Instant.EPOCH);
        assertEquals("Kurz", alt.getText());
    }

    @Test
    void dankOhneLinkNachVikunja() {
        assertFalse(WishDialog.thanksText().contains("Vikunja"));
        assertTrue(WishDialog.thanksText().contains("Meine Wünsche"));
    }

    @Test
    void titel() {
        assertEquals("Kurz", WishService.title("  Kurz \nmehr"));
        String lang = "Wort ".repeat(30);
        String t = WishService.title(lang);
        assertTrue(t.length() <= WishService.TITLE_LENGTH, t);
        assertTrue(t.endsWith("Wort…"), t);
    }

    @Test
    void dialogOhneVikunja() {
        WishDialog dialog = new WishDialog(new WishService(repository, wishRepository, new FakeClient()),
                new WishService.Context("/", null, "x", "1"));
        assertFalse(dialog.text.isEnabled());
        assertFalse(dialog.send.isEnabled());
    }
}
