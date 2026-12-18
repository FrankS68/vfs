package consulting.segieth.vfs.ai;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import com.sun.net.httpserver.HttpServer;

/** Nachgebaute OpenAI-kompatible Schnittstelle: merkt sich die Anfragen, antwortet aus einer Warteschlange. */
class FakeAiServer implements AutoCloseable {

    record Request(String path, String authorization, String body) {}
    record Response(int status, String body, String retryAfter) {}

    final List<Request> requests = new ArrayList<>();
    private final Deque<Response> queue = new ArrayDeque<>();
    private Response fallback = new Response(500, "{}", null);
    private final HttpServer server;

    FakeAiServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            Response r;
            synchronized (this) {
                requests.add(new Request(exchange.getRequestURI().getPath(),
                        exchange.getRequestHeaders().getFirst("Authorization"), body));
                r = queue.isEmpty() ? fallback : queue.poll();
            }
            byte[] bytes = r.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            if (r.retryAfter() != null) exchange.getResponseHeaders().add("Retry-After", r.retryAfter());
            exchange.sendResponseHeaders(r.status(), bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
    }

    /** Antwort des Modells mit diesem Text als Inhalt. */
    static String completion(String content) {
        return "{\"id\":\"x\",\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":"
                + quote(content) + "},\"finish_reason\":\"stop\"}]}";
    }

    static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    synchronized FakeAiServer then(int status, String body) {
        queue.add(new Response(status, body, null));
        return this;
    }

    synchronized FakeAiServer then(int status, String body, String retryAfter) {
        queue.add(new Response(status, body, retryAfter));
        return this;
    }

    synchronized FakeAiServer always(int status, String body) {
        fallback = new Response(status, body, null);
        return this;
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
