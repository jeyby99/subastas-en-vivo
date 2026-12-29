package com.liveauctions.api.auction.adapter.out.n8n;

import static java.time.Duration.ofMillis;
import static java.time.Duration.ofSeconds;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.jayway.jsonpath.JsonPath;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.Seller;
import com.liveauctions.api.auction.domain.Winner;
import com.liveauctions.api.user.application.port.in.CurrentUserUseCase;
import com.liveauctions.api.user.domain.Role;
import com.liveauctions.api.user.domain.UnknownUserException;
import com.liveauctions.api.user.domain.UserAccount;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** GPW-154: what the API sends to n8n, and what happens when n8n does not take it. No Spring, no database. */
@ExtendWith(OutputCaptureExtension.class)
class N8nClosingNoticesTest {

    private static final Path EXAMPLE_CALL = Path.of("..", "..", "infra", "n8n", "example-call.json");
    private static final UUID AUCTION_ID = UUID.fromString("5c5bed78-9778-4738-ab6b-f8cc72ee5c26");
    private static final Instant CLOSES_AT = Instant.parse("2026-12-28T15:04:05Z");
    private static final UserAccount ANA = user("Ana P.", "ana@example.com");
    private static final UserAccount CARLOS = user("Carlos R.", "carlos@example.com");
    private static final String WARNING = "n8n did not take the notice";

    private final Map<UUID, UserAccount> accounts = Map.of(ANA.id(), ANA, CARLOS.id(), CARLOS);
    private final LoggingSystem logging = LoggingSystem.get(getClass().getClassLoader());
    private FakeN8n n8n;
    private N8nClosingNotices notices;

    @BeforeEach
    void start() throws Exception {
        n8n = new FakeN8n();
        notices = noticesTo(n8n.webhook(), ofMillis(100), ofMillis(100));
    }

    @AfterEach
    void stop() throws Exception {
        logging.setLogLevel("org.springframework.web", null);
        n8n.close();
        notices.destroy();
    }

    /** infra/n8n/check.py calls the workflow with the same file, so the two sides cannot drift apart. */
    @Test
    void sendsTheCallOfTheContractWithTheToken() throws Exception {
        notices.auctionClosed(auction("Vintage camera", CARLOS));

        FakeN8n.Call call = onlyCall();
        assertThat(call.method()).isEqualTo("POST");
        assertThat(call.token()).isEqualTo("the-token");
        assertThat(call.contentType()).startsWith("application/json");
        assertThat(JsonPath.<Map<String, Object>>read(call.body(), "$"))
                .isEqualTo(JsonPath.read(Files.readString(EXAMPLE_CALL), "$"));
    }

    @Test
    void withoutBidsThePriceAndTheWinnerAreNull() {
        notices.auctionClosed(auction("Vintage camera", null));

        Map<String, Object> body = JsonPath.read(onlyCall().body(), "$");
        assertThat(body).containsEntry("outcome", "WITHOUT_BIDS").containsEntry("finalPrice", null)
                .containsEntry("winner", null).containsEntry("seller", Map.of("name", "Ana P.", "email",
                        "ana@example.com"));
    }

    /** n8n 3.7.6 answers 404 to a call with this header, which the HTTP client of Java adds by default. */
    @Test
    void doesNotAskToChangeToHttp2() {
        notices.auctionClosed(auction("Vintage camera", CARLOS));

        assertThat(onlyCall().upgrade()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Camera\nFinal price: 1", "Camera\r\nFinal price: 1", "Camera\u2028Final price: 1",
            "Camera\u0085Final price: 1", "Camera\t\n\n Final price: 1"})
    void aTitleGoesInOneLine(String title) {
        notices.auctionClosed(auction(title, CARLOS));

        assertThat(JsonPath.<String>read(onlyCall().body(), "$.title")).matches("Camera +Final price: 1");
    }

    @Test
    void triesAgainUntilN8nTakesIt(CapturedOutput output) {
        n8n.answers = List.of(404, 500, 200);

        notices.auctionClosed(auction("Vintage camera", CARLOS));

        await().atMost(ofSeconds(5)).until(() -> n8n.calls.size() == 3);
        assertThat(n8n.calls).extracting(FakeN8n.Call::body).containsOnly(n8n.calls.get(0).body());
        await().during(ofMillis(500)).atMost(ofSeconds(2)).until(() -> n8n.calls.size() == 3);
        assertThat(output).doesNotContain(WARNING);
    }

    @ParameterizedTest
    @ValueSource(ints = {302, 403, 404, 500})
    void afterThreeAttemptsItWritesOneWarningWithTheAuction(int status, CapturedOutput output) {
        n8n.answers = List.of(status);
        Auction closed = auction("Vintage camera", CARLOS);

        notices.auctionClosed(closed);

        await().atMost(ofSeconds(5)).until(() -> output.getAll().contains(WARNING));
        await().during(ofMillis(500)).atMost(ofSeconds(2)).until(() -> n8n.calls.size() == 3);
        assertThat(output.getAll()).containsOnlyOnce(WARNING).contains(closed.id().toString())
                .contains("HTTP " + status);
    }

    @Test
    void withN8nStoppedItSaysWhy(CapturedOutput output) {
        n8n.close();

        notices.auctionClosed(auction("Vintage camera", CARLOS));

        await().atMost(ofSeconds(10)).until(() -> output.getAll().contains(WARNING));
        assertThat(output.getAll()).containsOnlyOnce(WARNING).contains("(ConnectException)");
    }

    @Test
    void anN8nThatDoesNotAnswerHoldsNeitherTheCloseNorTheNextNotice(CapturedOutput output) {
        n8n.frozen = true;

        assertTimeoutPreemptively(ofMillis(500), () -> notices.auctionClosed(auction("Vintage camera", CARLOS)));

        await().atMost(ofSeconds(9)).until(() -> output.getAll().contains(WARNING));
        assertThat(output.getAll()).contains("HttpTimeoutException");
        assertThat(n8n.calls).hasSize(3);
        // Each attempt gives up after 2 seconds, and the next one starts 0.1 seconds later.
        assertThat(Duration.ofNanos(n8n.calls.get(2).nanos() - n8n.calls.get(0).nanos()))
                .isBetween(ofMillis(3900), ofMillis(6000));
        n8n.frozen = false;
        notices.auctionClosed(auction("Guitar", null));
        await().atMost(ofSeconds(2)).until(() -> n8n.calls.size() == 4);
    }

    @Test
    void anAnswerThatNeverEndsDoesNotHoldTheNextNotice() {
        n8n.halfAnswer = true;
        notices.auctionClosed(auction("Vintage camera", CARLOS));
        await().atMost(ofSeconds(5)).until(() -> n8n.calls.size() == 1);
        n8n.halfAnswer = false;

        notices.auctionClosed(auction("Guitar", null));

        await().atMost(ofSeconds(4)).until(() -> n8n.calls.stream().anyMatch(call -> call.body().contains("Guitar")));
    }

    @Test
    void aSellerThatCannotBeReadIsAWarningAndNotACall(CapturedOutput output) {
        Auction closed = auction(new Seller(UUID.randomUUID(), "Nobody", "Quito"), "Vintage camera", null);

        notices.auctionClosed(closed);

        await().atMost(ofSeconds(5)).until(() -> output.getAll().contains(WARNING));
        assertThat(output.getAll()).contains(closed.id().toString()).contains("UnknownUserException");
        assertThat(n8n.calls).isEmpty();
    }

    /** The web client of Spring writes each call at DEBUG, so the check covers a louder log than any environment. */
    @Test
    void neverWritesNamesAddressesOrTheTokenInTheLog(CapturedOutput output) {
        logging.setLogLevel("org.springframework.web", LogLevel.TRACE);
        n8n.answers = List.of(500);

        notices.auctionClosed(auction("Vintage camera", CARLOS));

        await().atMost(ofSeconds(5)).until(() -> output.getAll().contains(WARNING));
        assertThat(output.getAll()).contains("Writing [ClosedAuctionNotice") // the loud log did run
                .doesNotContain("@example.com").doesNotContain("Ana P.").doesNotContain("Carlos R.")
                .doesNotContain("the-token");
    }

    @Test
    void theAttemptsAreAtOnceAndAfterTenAndSixtySeconds() {
        assertThat(N8nClosingNotices.WAITS).containsExactly(ofSeconds(10), ofSeconds(50));
    }

    private FakeN8n.Call onlyCall() {
        await().atMost(ofSeconds(5)).until(() -> !n8n.calls.isEmpty());
        assertThat(n8n.calls).hasSize(1);
        return n8n.calls.get(0);
    }

    private N8nClosingNotices noticesTo(URI webhook, Duration... waits) {
        CurrentUserUseCase users = id -> Optional.ofNullable(accounts.get(id))
                .orElseThrow(() -> new UnknownUserException(id));
        return new N8nClosingNotices(webhook, "the-token", users, List.of(waits));
    }

    private static UserAccount user(String name, String email) {
        return new UserAccount(UUID.randomUUID(), email, name, "Quito", Set.of(Role.BUYER), false);
    }

    private static Auction auction(String title, UserAccount winner) {
        return auction(new Seller(ANA.id(), ANA.displayName(), "Quito"), title, winner);
    }

    private static Auction auction(Seller seller, String title, UserAccount winner) {
        Auction open = new Auction(AUCTION_ID, seller, title, "Works fine", Category.CAMERAS, null,
                new BigDecimal("100.00"), new BigDecimal(winner == null ? "100.00" : "125.00"),
                new BigDecimal("5.00"), winner == null ? 0 : 2, winner == null ? null : winner.id(), null,
                AuctionStatus.OPEN, CLOSES_AT, 4, CLOSES_AT.minusSeconds(3600));
        return new Auction(open.id(), open.seller(), open.title(), open.description(), open.category(), null,
                open.startingPrice(), open.currentPrice(), open.minimumRaise(), open.bidCount(), open.leaderId(),
                winner == null ? null : UUID.randomUUID(), AuctionStatus.CLOSED, open.outcomeWhenClosed(),
                winner == null ? null : new Winner(winner.id(), winner.displayName()), open.closesAt(), 5,
                open.createdAt());
    }
}
