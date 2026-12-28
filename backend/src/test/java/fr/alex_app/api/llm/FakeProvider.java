package fr.alex_app.api.llm;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * A local OpenAI-compatible provider for the tests: `GET /v1/models` and `POST /v1/chat/completions`, keys checked,
 * answers scripted per test. Records what it received (never asserted on content outside the tests).
 */
public final class FakeProvider implements AutoCloseable {

    public record Received(String method, String path, String authorization, String body) {
    }

    private final HttpServer server;
    public final Set<String> acceptedKeys = ConcurrentHashMap.newKeySet();
    public final List<String> models = new CopyOnWriteArrayList<>(List.of("fake-large", "fake-small"));
    public final List<Received> received = new CopyOnWriteArrayList<>();
    /** The chat answer: from the request body to a handler; default a small non-stream completion. */
    public volatile Function<String, Script> chat = body -> Script.json(200, """
            {"id":"cmpl-1","object":"chat.completion","model":"fake-large","choices":[{"index":0,
            "message":{"role":"assistant","content":"OK"},"finish_reason":"stop"}],
            "usage":{"prompt_tokens":10,"completion_tokens":2,"total_tokens":12}}""");

    /** What to answer: status, content type and chunks (each written then flushed, after its delay). */
    public record Script(int status, String contentType, List<String> chunks, long delayMillis) {
        public static Script json(int status, String body) {
            return new Script(status, "application/json", List.of(body), 0);
        }

        public static Script sse(List<String> events, long delayMillis) {
            return new Script(200, "text/event-stream", events, delayMillis);
        }
    }

    public FakeProvider() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/models", this::models);
        server.createContext("/v1/chat/completions", this::chat);
        server.setExecutor(java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor());
        server.start();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
    }

    private boolean authorized(HttpExchange ex) throws IOException {
        String auth = ex.getRequestHeaders().getFirst("Authorization");
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        received.add(new Received(ex.getRequestMethod(), ex.getRequestURI().getPath(), auth, body));
        ex.setAttribute("body", body);
        if (auth == null || !auth.startsWith("Bearer ") || !acceptedKeys.contains(auth.substring(7))) {
            write(ex, 401, "application/json", "{\"error\":{\"message\":\"bad key\",\"code\":\"invalid_api_key\"}}");
            return false;
        }
        return true;
    }

    private void models(HttpExchange ex) throws IOException {
        if (!authorized(ex)) {
            return;
        }
        String data = String.join(",", models.stream().map(m -> "{\"id\":\"" + m + "\",\"object\":\"model\"}").toList());
        write(ex, 200, "application/json", "{\"object\":\"list\",\"data\":[" + data + "]}");
    }

    private void chat(HttpExchange ex) throws IOException {
        if (!authorized(ex)) {
            return;
        }
        Script s = chat.apply((String) ex.getAttribute("body"));
        ex.getResponseHeaders().set("Content-Type", s.contentType());
        ex.sendResponseHeaders(s.status(), 0);
        try (OutputStream out = ex.getResponseBody()) {
            out.flush(); // headers now, as a real provider does before its first token
            for (String chunk : s.chunks()) {
                if (s.delayMillis() > 0) {
                    Thread.sleep(s.delayMillis());
                }
                out.write(chunk.getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            // the router went away (client cancelled): fine
        }
    }

    private static void write(HttpExchange ex, int status, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
