package com.liveauctions.api.auction.adapter.out.n8n;

import com.liveauctions.api.shared.n8n.N8nWebhook;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Plays the webhook of n8n on a free port of this computer: keeps each call and gives the next answer. */
final class FakeN8n implements AutoCloseable {

    record Call(String method, String token, String contentType, String upgrade, String body, long nanos) {
    }

    final List<Call> calls = new CopyOnWriteArrayList<>();
    /** The status of each answer, in order. The last one repeats. */
    volatile List<Integer> answers = List.of(200);
    volatile boolean frozen;
    /** Sends the status and the start of the answer, and never the rest. */
    volatile boolean halfAnswer;

    private final ExecutorService threads = Executors.newCachedThreadPool();
    private final HttpServer server;

    FakeN8n() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(threads);
        server.createContext("/webhook/auction-closed", exchange -> {
            calls.add(new Call(exchange.getRequestMethod(),
                    exchange.getRequestHeaders().getFirst(N8nWebhook.TOKEN_HEADER),
                    exchange.getRequestHeaders().getFirst("Content-Type"),
                    exchange.getRequestHeaders().getFirst("Upgrade"),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8), System.nanoTime()));
            if (halfAnswer) {
                exchange.sendResponseHeaders(200, 100);
                exchange.getResponseBody().write('{');
                exchange.getResponseBody().flush();
            } else if (!frozen) {
                exchange.sendResponseHeaders(answers.get(Math.min(calls.size(), answers.size()) - 1), -1);
                exchange.close();
            }
        });
        server.start();
    }

    URI webhook() {
        return URI.create("http://localhost:" + server.getAddress().getPort() + "/webhook/auction-closed");
    }

    @Override
    public void close() {
        server.stop(0);
        threads.shutdownNow();
    }
}
