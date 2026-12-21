package consulting.segieth.feedback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import consulting.segieth.feedback.VikunjaClient.Target;
import consulting.segieth.feedback.VikunjaClient.Task;
import consulting.segieth.feedback.VikunjaClient.VikunjaException;

/** Vikunja-Schnittstelle gegen einen kleinen Test-Server. */
class VikunjaClientTest {

    record Request(String method, String path, String auth, String body) {}

    HttpServer server;
    String base;
    final List<Request> requests = new ArrayList<>();
    int status = 200;
    String answer = "{}";
    /** Abweichende Antworten je Pfad: Status und Text. */
    final java.util.Map<String, Object[]> byPath = new java.util.HashMap<>();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void handle(HttpExchange ex) throws IOException {
        requests.add(new Request(ex.getRequestMethod(), ex.getRequestURI().getPath(),
                ex.getRequestHeaders().getFirst("Authorization"),
                new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
        Object[] special = byPath.get(ex.getRequestURI().getPath());
        int code = special != null ? (int) special[0] : status;
        byte[] out = (special != null ? (String) special[1] : answer).getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(code, out.length);
        ex.getResponseBody().write(out);
        ex.close();
    }

    @Test
    void aufgabeAnlegen() {
        status = 201;
        answer = "{\"id\":42,\"index\":7,\"identifier\":\"#7\",\"title\":\"x\"}";
        Task task = new VikunjaClient().createTask(new Target(base + "/api/v1/", 3, " geheim "), "Titel", "<p>Text</p>");

        assertEquals(42, task.id());
        assertEquals("#7", task.identifier());
        assertEquals(base + "/tasks/42", task.url());
        Request r = requests.get(0);
        assertEquals("PUT", r.method());
        assertEquals("/api/v1/projects/3/tasks", r.path());
        assertEquals("Bearer geheim", r.auth());
        assertTrue(r.body().contains("\"title\":\"Titel\""), r.body());
        assertTrue(r.body().contains("\"description\":\"<p>Text</p>\""), r.body());
    }

    @Test
    void projektPruefen() {
        answer = "{\"id\":3,\"title\":\"VFS-Wünsche\"}";
        assertEquals("VFS-Wünsche", new VikunjaClient().projectTitle(new Target(base, 3, "t")));
        assertEquals("/api/v1/token/test", requests.get(0).path(), "erst den Token selbst");
        assertEquals("GET", requests.get(1).method());
        assertEquals("/api/v1/projects/3", requests.get(1).path());
    }

    /** Vikunja meldet fehlende Rechte wie einen falschen Token mit 401; der Token-Test unterscheidet. */
    @Test
    void gueltigerTokenOhneRecht() {
        byPath.put("/api/v1/token/test", new Object[] {200, "{\"message\":\"ok\"}"});
        status = 401;
        answer = "{\"code\":11,\"message\":\"missing, malformed, expired or otherwise invalid token provided\"}";
        String m = assertThrows(VikunjaException.class,
                () -> new VikunjaClient().projectTitle(new Target(base, 15, "tk_abc"))).getMessage();
        assertTrue(m.contains("gültig, darf das Projekt aber nicht lesen"), m);
        assertTrue(m.contains("Projects → read_one"), m);

        m = assertThrows(VikunjaException.class,
                () -> new VikunjaClient().createTask(new Target(base, 15, "tk_abc"), "t", "d")).getMessage();
        assertTrue(m.contains("Tasks → create"), m);
    }

    @Test
    void tokenOhneTk() {
        status = 401;
        String m = assertThrows(VikunjaException.class,
                () -> new VikunjaClient().projectTitle(new Target(base, 3, "passwort"))).getMessage();
        assertTrue(m.contains("ungültig oder abgelaufen"), m);
        assertTrue(m.contains("gespeichertes Passwort"), m);
        assertFalse(VikunjaClient.invalidToken("tk_x").contains("Passwort"));
        assertEquals(1, requests.size(), "ungültiger Token: Projekt gar nicht erst abfragen");
    }

    /** Altes Vikunja ohne /token/test: dann entscheidet das Projekt. */
    @Test
    void ohneTokenTest() {
        byPath.put("/api/v1/token/test", new Object[] {404, "{}"});
        answer = "{\"id\":3,\"title\":\"Alt\"}";
        assertEquals("Alt", new VikunjaClient().projectTitle(new Target(base, 3, "tk_t")));
    }

    @Test
    void fehlerOhneToken() {
        status = 401;
        answer = "{\"code\":11,\"message\":\"invalid token\"}";
        VikunjaException e = assertThrows(VikunjaException.class,
                () -> new VikunjaClient().projectTitle(new Target(base, 3, "geheim123")));
        assertTrue(e.getMessage().contains("Token ab"), e.getMessage());
        assertFalse(e.getMessage().contains("geheim123"));

        status = 404;
        assertTrue(assertThrows(VikunjaException.class,
                () -> new VikunjaClient().projectTitle(new Target(base, 9, "t"))).getMessage().contains("Projekt 9"));

        status = 500;
        answer = "{\"message\":\"kaputt\"}";
        assertEquals("Vikunja antwortet mit HTTP 500: kaputt", assertThrows(VikunjaException.class,
                () -> new VikunjaClient().projectTitle(new Target(base, 3, "t"))).getMessage());

        assertTrue(assertThrows(VikunjaException.class,
                () -> new VikunjaClient().projectTitle(new Target(base, 3, ""))).getMessage().contains("Kein API-Token"));
        assertTrue(assertThrows(VikunjaException.class,
                () -> new VikunjaClient().projectTitle(new Target("ftp://x", 3, "t"))).getMessage().contains("Ungültige Adresse"));
        assertFalse(new Target(base, 3, "geheim123").toString().contains("geheim123"));
    }

    @Test
    void nichtErreichbar() {
        server.stop(0);
        VikunjaException e = assertThrows(VikunjaException.class,
                () -> new VikunjaClient().projectTitle(new Target(base, 3, "t")));
        assertTrue(e.getMessage().startsWith("127.0.0.1 nicht erreichbar"), e.getMessage());
    }

    @Test
    void standDerAufgabe() {
        byPath.put("/api/v1/tasks/1", new Object[] {200, "{\"id\":1,\"done\":true}"});
        byPath.put("/api/v1/tasks/2", new Object[] {200, "{\"id\":2,\"done\":false}"});
        byPath.put("/api/v1/tasks/3", new Object[] {404, "{\"code\":4002,\"message\":\"The task does not exist.\"}"});
        byPath.put("/api/v1/tasks/4", new Object[] {401, "{\"code\":11}"});
        VikunjaClient c = new VikunjaClient();
        Target t = new Target(base, 15, "tk_x");
        assertEquals(VikunjaClient.TaskState.DONE, c.taskState(t, 1));
        assertEquals(VikunjaClient.TaskState.OPEN, c.taskState(t, 2));
        assertEquals(VikunjaClient.TaskState.GONE, c.taskState(t, 3));
        String m = assertThrows(VikunjaException.class, () -> c.taskState(t, 4)).getMessage();
        assertTrue(m.contains("Tasks → read_one"), m);
    }

    @Test
    void adresse() {
        assertEquals("https://v.fritz.box", VikunjaClient.webBase("https://v.fritz.box/api/v1/"));
        assertEquals("https://v.fritz.box/vikunja", VikunjaClient.webBase(" https://v.fritz.box/vikunja// "));
        assertEquals("https://v.fritz.box/api/v1/projects/1", VikunjaClient.uri("https://v.fritz.box", "/projects/1").toString());
    }
}
