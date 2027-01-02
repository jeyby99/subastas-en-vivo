package com.liveauctions.api.assistant;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The Gemini API as far as GPW-153 uses it, on this computer. An embedding has one number for each idea of
 * {@link #IDEAS}, so two texts are close when they talk about the same idea with other words.
 */
public class FakeGemini implements AutoCloseable {

    public static final String KEY = "test-only-gemini-key";

    private static final List<List<String>> IDEAS = List.of(
            List.of("bicicleta", "pedalear"),
            List.of("guitarra", "música"),
            List.of("cuánto hay que pujar", "subir una puja", "dijo que gané"),
            List.of("quién gana", "quién se lleva"));

    private final JsonMapper json = new JsonMapper();
    private final HttpServer server;
    private final ExecutorService threads = Executors.newCachedThreadPool();
    private final List<String> requests = new CopyOnWriteArrayList<>();
    /** Gets the codes of the rules that arrived and gives the text that the model writes. */
    private volatile Function<List<String>, String> writer;
    private volatile int status = 200;
    /** How long the body waits after the headers, for a provider that starts to answer and stops. */
    private volatile long stallMillis;
    private volatile long delayMillis;
    private final Map<String, Queue<Integer>> nextStatuses = new ConcurrentHashMap<>();

    public FakeGemini() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/", this::answer);
        server.setExecutor(threads); // a slow answer does not stop the next one
        server.start();
        reset();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1beta";
    }

    public void reset() {
        requests.clear();
        status = 200;
        delayMillis = 0;
        stallMillis = 0;
        nextStatuses.clear();
        writer = codes -> draft(true, "Respuesta de prueba.", codes);
    }

    public void failWith(int status) {
        this.status = status;
    }

    public void answerAfter(long millis) {
        this.delayMillis = millis;
    }

    public void stallTheBody(long millis) {
        this.stallMillis = millis;
    }

    /** Only the next calls to one operation fail, one for each status, and the ones after them work. */
    public void failNext(String operation, Integer... statuses) {
        nextStatuses.put(operation, new ConcurrentLinkedQueue<>(List.of(statuses)));
    }

    public void write(Function<List<String>, String> writer) {
        this.writer = writer;
    }

    /** The bodies of the requests of one operation, for example generateContent. */
    public List<String> requests(String operation) {
        return requests.stream().filter(request -> request.startsWith(operation)).toList();
    }

    public List<String> requests() {
        return requests;
    }

    public String draft(boolean answered, String answer, List<String> rules) {
        return json.writeValueAsString(Map.of("answered", answered, "answer", answer, "rules", rules));
    }

    private void answer(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String operation = path.substring(path.lastIndexOf(':') + 1);
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        requests.add(operation + " " + body);
        int code = KEY.equals(exchange.getRequestHeaders().getFirst("x-goog-api-key")) ? statusOf(operation) : 403;
        Object answer = code != 200 ? Map.of("error", Map.of("message", "echo: " + body))
                : operation.equals("batchEmbedContents") ? embeddings(json.readTree(body)) : content(json.readTree(body));
        byte[] bytes = json.writeValueAsBytes(answer);
        pause(delayMillis);
        exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(code, bytes.length);
        try (exchange) {
            if (stallMillis > 0) {
                exchange.getResponseBody().flush(); // the headers leave now, and the body later
                pause(stallMillis);
            }
            exchange.getResponseBody().write(bytes);
        }
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private int statusOf(String operation) {
        Queue<Integer> next = nextStatuses.get(operation);
        Integer failure = next == null ? null : next.poll();
        return failure == null ? status : failure;
    }

    private Object embeddings(JsonNode body) {
        List<Object> embeddings = new ArrayList<>();
        for (JsonNode request : body.path("requests")) {
            embeddings.add(Map.of("values", meaning(request.path("content").path("parts").path(0).path("text")
                    .asString().toLowerCase(), request.path("outputDimensionality").asInt())));
        }
        return Map.of("embeddings", embeddings);
    }

    private static float[] meaning(String text, int size) {
        float[] numbers = new float[size];
        // Without a known idea, a search or a question has nothing to do with any passage.
        numbers[text.startsWith("task:") ? size - 2 : size - 1] = 0.1f;
        for (int idea = 0; idea < IDEAS.size(); idea++) {
            if (IDEAS.get(idea).stream().anyMatch(text::contains)) {
                numbers[idea] = 1;
            }
        }
        return numbers;
    }

    private Object content(JsonNode body) {
        // The suggestion of a text sends a photo (GPW-152), and the assistant a JSON with the rules.
        String sent = body.path("contents").path(0).path("parts").path(0).path("text").asString("");
        JsonNode message = json.readTree(sent.startsWith("{") ? sent : "{}");
        List<String> codes = new ArrayList<>();
        message.path("reglas").forEach(rule -> codes.add(rule.path("codigo").asString()));
        String text = writer.apply(codes);
        return Map.of("candidates", text == null ? List.of()
                : List.of(Map.of("content", Map.of("role", "model", "parts", List.of(Map.of("text", text))))));
    }

    @Override
    public void close() {
        server.stop(0);
        threads.shutdownNow();
    }
}
