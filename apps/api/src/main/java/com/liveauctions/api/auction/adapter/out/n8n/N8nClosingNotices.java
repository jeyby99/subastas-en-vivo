package com.liveauctions.api.auction.adapter.out.n8n;

import com.liveauctions.api.auction.application.port.out.ClosingNotices;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.user.application.port.in.CurrentUserUseCase;
import com.liveauctions.api.user.domain.UserAccount;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * Tells n8n that an auction closed, and its workflow writes the e-mails (GPW-154). The call carries the
 * addresses, so the log gets only the id of the auction and the kind of failure, never the call.
 *
 * <p>It works in a thread of its own, because n8n can be stopped or slow. The attempts live only in
 * memory: a notice that is waiting for the next one is lost when the API stops.
 */
class N8nClosingNotices implements ClosingNotices, DisposableBean {

    static final String TOKEN_HEADER = "X-Webhook-Token";

    /** Three attempts: at once, and about 10 and 60 seconds later. n8n needs half a minute to start. */
    static final List<Duration> WAITS = List.of(Duration.ofSeconds(10), Duration.ofSeconds(50));

    private static final Duration ATTEMPT_LIMIT = Duration.ofSeconds(2);
    private static final Logger log = LoggerFactory.getLogger(N8nClosingNotices.class);

    private final URI webhook;
    private final String token;
    private final CurrentUserUseCase accounts;
    private final List<Duration> waits;
    private final RestClient n8n;
    private final ScheduledThreadPoolExecutor attempts = new ScheduledThreadPoolExecutor(1,
            work -> new Thread(work, "n8n-notices"));

    N8nClosingNotices(URI webhook, String token, CurrentUserUseCase accounts, List<Duration> waits) {
        this.webhook = webhook;
        this.token = token;
        this.accounts = accounts;
        this.waits = waits;
        // By default Java asks to change to HTTP/2 with an Upgrade header. n8n keeps that header for its
        // WebSockets, and answers 404 to the call.
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build());
        requests.setReadTimeout(ATTEMPT_LIMIT);
        this.n8n = RestClient.builder().requestFactory(requests).build();
        attempts.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
    }

    @Override
    public void auctionClosed(Auction closed) {
        attempts.execute(() -> attempt(closed, 0));
    }

    private void attempt(Auction closed, int failures) {
        try {
            send(closed);
        } catch (RuntimeException e) {
            if (failures < waits.size() && !attempts.isShutdown()) {
                attempts.schedule(() -> attempt(closed, failures + 1), waits.get(failures).toMillis(),
                        TimeUnit.MILLISECONDS);
            } else {
                log.warn("No e-mails for the close of auction {}: n8n did not take the notice ({})", closed.id(),
                        reason(e));
            }
        }
    }

    private void send(Auction closed) {
        UserAccount seller = accounts.current(closed.seller().id());
        UserAccount winner = closed.winner() == null ? null : accounts.current(closed.winner().id());
        HttpStatusCode answer = n8n.post().uri(webhook)
                .header(TOKEN_HEADER, token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(ClosedAuctionNotice.of(closed, seller, winner))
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
    @Override
    public void destroy() throws InterruptedException {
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
