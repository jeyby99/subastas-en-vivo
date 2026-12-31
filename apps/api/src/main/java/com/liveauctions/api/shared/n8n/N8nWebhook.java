package com.liveauctions.api.shared.n8n;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * Calls the workflow of n8n that writes the e-mails (GPW-154). The calls carry addresses, so the log gets
 * only what the caller says about a failure and its kind, never the call.
 *
 * <p>It works in a thread of its own, because n8n can be stopped or slow. The attempts live only in
 * memory: a call that is waiting for the next one is lost when the API stops.
 */
public final class N8nWebhook {

    public static final String TOKEN_HEADER = "X-Webhook-Token";

    /** Three attempts: at once, and about 10 and 60 seconds later. n8n needs half a minute to start. */
    public static final List<Duration> WAITS = List.of(Duration.ofSeconds(10), Duration.ofSeconds(50));

    private static final Duration ATTEMPT_LIMIT = Duration.ofSeconds(2);
    private static final Pattern LINE_BREAKS = Pattern.compile("[\\p{Cc}\\p{Zl}\\p{Zp}]+");
    private static final Logger log = LoggerFactory.getLogger(N8nWebhook.class);

    private final URI webhook;
    private final String token;
    private final List<Duration> waits;
    private final RestClient n8n;
    private final ScheduledThreadPoolExecutor attempts = new ScheduledThreadPoolExecutor(1,
            work -> new Thread(work, "n8n-notices"));

    public N8nWebhook(URI webhook, String token, List<Duration> waits) {
        this.webhook = webhook;
        this.token = token;
        this.waits = waits;
        // By default Java asks to change to HTTP/2 with an Upgrade header. n8n keeps that header for its
        // WebSockets, and answers 404 to the call.
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build());
        requests.setReadTimeout(ATTEMPT_LIMIT);
        this.n8n = RestClient.builder().requestFactory(requests).build();
        attempts.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
    }

    /** Empty without APP_N8N_WEBHOOK_URL. An address without its token stops the start: n8n would refuse every call. */
    public static Optional<URI> addressOf(String webhookUrl, String token) {
        if (webhookUrl.isBlank()) {
            return Optional.empty();
        }
        if (token.isBlank()) {
            throw new IllegalStateException("APP_N8N_WEBHOOK_URL needs APP_N8N_WEBHOOK_TOKEN: see infra/n8n/README.md");
        }
        if (!webhookUrl.matches("https?://\\S+")) {
            throw new IllegalStateException("APP_N8N_WEBHOOK_URL must be an http or https address");
        }
        return Optional.of(URI.create(webhookUrl));
    }

    /** Users write some texts: a line break could add a false line to the e-mail, such as another price. */
    public static String oneLine(String text) {
        return LINE_BREAKS.matcher(text).replaceAll(" ");
    }

    /**
     * Returns at once.
     *
     * @param lost what the log says when no attempt worked, without names or addresses
     * @param body reads the data again in each attempt
     */
    public void call(String lost, Supplier<Object> body) {
        attempts.execute(() -> attempt(lost, body, 0));
    }

    private void attempt(String lost, Supplier<Object> body, int failures) {
        try {
            send(body.get());
        } catch (RuntimeException e) {
            if (failures < waits.size() && !attempts.isShutdown()) {
                attempts.schedule(() -> attempt(lost, body, failures + 1), waits.get(failures).toMillis(),
                        TimeUnit.MILLISECONDS);
            } else {
                log.warn("{}: n8n did not take the notice ({})", lost, reason(e));
            }
        }
    }

    private void send(Object body) {
        HttpStatusCode answer = n8n.post().uri(webhook)
                .header(TOKEN_HEADER, token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .onStatus(status -> true, (request, response) -> { })
                .toBodilessEntity()
                .getStatusCode();
        if (!answer.is2xxSuccessful()) {
            throw new NotTakenException(answer);
        }
    }

    /** The message of an exception could repeat the call, so only its kind goes to the log. */
    private static String reason(RuntimeException e) {
        if (e instanceof NotTakenException) {
            return e.getMessage();
        }
        // Spring wraps the failure of the connection, which is the useful part.
        Throwable failure = e instanceof ResourceAccessException ? e.getCause() : e;
        return failure.getClass().getSimpleName();
    }

    /** Lets the attempt on its way finish. The ones that wait for their turn are lost. */
    public void close() throws InterruptedException {
        attempts.shutdown();
        if (!attempts.awaitTermination(5, TimeUnit.SECONDS)) {
            attempts.shutdownNow();
        }
    }

    private static final class NotTakenException extends RuntimeException {

        NotTakenException(HttpStatusCode answer) {
            super("HTTP " + answer.value());
        }
    }
}
