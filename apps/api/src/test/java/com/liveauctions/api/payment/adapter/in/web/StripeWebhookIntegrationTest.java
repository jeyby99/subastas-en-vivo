package com.liveauctions.api.payment.adapter.in.web;

import static com.liveauctions.api.payment.adapter.in.web.StripeSignatures.sign;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.auction.application.port.in.BidPlacement;
import com.liveauctions.api.auction.application.port.in.CloseAuctionUseCase;
import com.liveauctions.api.auction.application.port.in.PlaceBidUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.auction.domain.NewBid;
import com.liveauctions.api.payment.application.port.in.ChargeWinnerUseCase;
import com.liveauctions.api.payment.application.port.in.EndRecoveryUseCase;
import com.liveauctions.api.payment.application.port.out.PaymentProvider;
import com.liveauctions.api.payment.application.port.out.PaymentProviderException;
import com.liveauctions.api.payment.domain.PaymentRequest;
import com.liveauctions.api.payment.domain.SavedCard;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * GPW-133 end to end inside the API, against PostgreSQL 17 in Docker: a real close charges the winner
 * through a simulated Stripe, and webhooks signed like Stripe signs them move the payment and the
 * auction. No request goes to Stripe. The schedulers are off so each test decides when things happen.
 */
@SpringBootTest(properties = {
        "app.closing.enabled=false",
        "app.stripe.webhook-secret=" + StripeWebhookIntegrationTest.WEBHOOK_SECRET})
@Import({TestcontainersConfiguration.class, StripeWebhookIntegrationTest.SimulatedStripe.class})
class StripeWebhookIntegrationTest {

    /** A made-up secret for these tests only; real ones come from STRIPE_WEBHOOK_SECRET. */
    static final String WEBHOOK_SECRET = "whsec_test_only_not_a_real_secret";

    @TestConfiguration(proxyBeanMethods = false)
    static class SimulatedStripe {

        @Bean
        @Primary
        RecordingProvider simulatedStripe() {
            return new RecordingProvider();
        }
    }

    /** Like Stripe: the same idempotency key gives back the same PaymentIntent id. */
    static class RecordingProvider implements PaymentProvider {

        final List<PaymentRequest> requests = new CopyOnWriteArrayList<>();
        volatile boolean refuseForGood;
        /** Runs while Stripe "works", before its answer reaches the platform. */
        volatile Consumer<PaymentRequest> beforeAnswer;

        @Override
        public boolean isEnabled() {
            return true;
        }

        @Override
        public String createPayment(PaymentRequest request) {
            requests.add(request);
            if (refuseForGood) {
                throw PaymentProviderException.permanent("simulated invalid request", "HTTP 400 parameter_unknown",
                        null);
            }
            if (beforeAnswer != null) {
                beforeAnswer.accept(request);
            }
            return paymentId(request);
        }

        static String paymentId(PaymentRequest request) {
            return "pi_sim_" + request.idempotencyKey().replace("-", "");
        }
    }

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private AuctionRepository auctions;

    @Autowired
    private PlaceBidUseCase bidding;

    @Autowired
    private CloseAuctionUseCase closing;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private RecordingProvider stripe;

    @Autowired
    private ChargeWinnerUseCase chargeWinner;

    @Autowired
    private EndRecoveryUseCase endRecovery;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        stripe.requests.clear();
        stripe.refuseForGood = false;
        stripe.beforeAnswer = null;
    }

    private UUID createUser(String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into users (id, email, password_hash, display_name, city)
                values (?, ?, 'not-a-real-hash', ?, 'Quito')
                """, id, id + "@test.local", name);
        return id;
    }

    private Auction publish() {
        return auctions.create(createUser("Ana Seller"), new NewAuction("Vintage camera", "Good condition",
                Category.CAMERAS, new BigDecimal("120"), Instant.now().plus(2, ChronoUnit.HOURS), null));
    }

    private void close(UUID auctionId) {
        jdbc.update("update auctions set closes_at = now() - interval '1 second' where id = ?", auctionId);
        closing.closeDueAuctions();
    }

    /** Closes an auction won by Sara at 125.50, over a lower bid of Luis. */
    private BidPlacement closeWithWinner(Auction auction) {
        return closeWithWinner(auction, createUser("Sara Buyer"));
    }

    private BidPlacement closeWithWinner(Auction auction, UUID winner) {
        bidding.place(auction.id(), createUser("Luis Buyer"), new NewBid(new BigDecimal("120"), "key-1"));
        BidPlacement winning = bidding.place(auction.id(), winner,
                new NewBid(new BigDecimal("125.50"), "key-1"));
        close(auction.id());
        // The charge runs on its own thread: wait until the simulated Stripe has answered.
        await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.queryForObject("""
                select count(*) from payment_attempts
                where bid_id = ? and (provider_reference is not null or send_error is not null)
                """, Integer.class, winning.bid().id()) == 1);
        return winning;
    }

    /** A buyer whose newest registration was never finished, so their verified card stays in use. */
    private UUID createBuyerWithCard(SavedCard card) {
        UUID user = createUser("Sara Buyer");
        jdbc.update("insert into payment_customers (user_id, customer_reference, created_at) values (?, ?, now())",
                user, card.customerReference());
        insertRegistration(user, "pm_old_" + user, Duration.ofHours(3));
        insertRegistration(user, card.paymentMethodReference(), Duration.ofHours(2));
        insertRegistration(user, null, Duration.ofHours(1));
        return user;
    }

    /** Returns the id of Stripe for the registration. */
    private String insertRegistration(UUID user, String verifiedCard, Duration age) {
        Timestamp createdAt = Timestamp.from(Instant.now().minus(age));
        String setupReference = "seti_" + UUID.randomUUID();
        jdbc.update("""
                insert into card_registrations (id, user_id, setup_reference, payment_method_reference, verified_at,
                                                created_at)
                values (?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), user, setupReference, verifiedCard,
                verifiedCard == null ? null : createdAt, createdAt);
        return setupReference;
    }

    private Map<String, Object> attemptOf(UUID bidId) {
        return jdbc.queryForMap("select * from payment_attempts where bid_id = ?", bidId);
    }

    private Map<String, Object> auctionRow(UUID auctionId) {
        return jdbc.queryForMap("select status, outcome, version from auctions where id = ?", auctionId);
    }

    private static String event(String eventId, String type, String paymentIntent, Object attemptId, long amount) {
        return """
                {"id":"%s","object":"event","api_version":"2025-01-27.acacia","created":%d,"type":"%s",
                 "data":{"object":{"id":"%s","object":"payment_intent","amount":%d,"currency":"usd",
                 "status":"succeeded","metadata":{"attemptId":"%s"}}}}
                """.formatted(eventId, Instant.now().getEpochSecond(), type, paymentIntent, amount, attemptId);
    }

    private static String cardEvent(String setupReference, String customer, String card) {
        return """
                {"id":"evt_%s","object":"event","api_version":"2025-01-27.acacia","created":%d,
                 "type":"setup_intent.succeeded","data":{"object":{"id":"%s","object":"setup_intent",
                 "customer":"%s","payment_method":"%s","status":"succeeded","usage":"off_session"}}}
                """.formatted(UUID.randomUUID(), Instant.now().getEpochSecond(), setupReference, customer, card);
    }

    /** Every attempt of a bid, the first one first. */
    private List<Map<String, Object>> attemptsOf(UUID bidId) {
        return jdbc.queryForList("select * from payment_attempts where bid_id = ? order by attempt_number", bidId);
    }

    private void decline(Map<String, Object> attempt) throws Exception {
        deliver(event("evt_" + UUID.randomUUID(), "payment_intent.payment_failed",
                (String) attempt.get("provider_reference"), attempt.get("id"), 12_550L))
                .andExpect(jsonPath("$.result").value("APPLIED"));
    }

    private ResultActions deliver(String payload, String signature) throws Exception {
        var request = post("/api/webhooks/stripe").contentType(MediaType.APPLICATION_JSON).content(payload);
        if (signature != null) {
            request.header("Stripe-Signature", signature);
        }
        return mvc.perform(request);
    }

    private ResultActions deliver(String payload) throws Exception {
        return deliver(payload, sign(payload, Instant.now().getEpochSecond(), WEBHOOK_SECRET));
    }

    @Test
    void closingChargesOnlyTheWinnerForTheStoredFinalPrice() {
        Auction auction = publish();
        BidPlacement winning = closeWithWinner(auction);

        Map<String, Object> attempt = attemptOf(winning.bid().id());
        assertThat(attempt).containsEntry("status", "PENDING").containsEntry("attempt_number", 1)
                .containsEntry("currency", "usd");
        assertThat((BigDecimal) attempt.get("amount")).isEqualByComparingTo("125.50");
        assertThat(jdbc.queryForObject("""
                select count(*) from payment_attempts p join bids b on b.id = p.bid_id where b.auction_id = ?
                """, Integer.class, auction.id())).isEqualTo(1);
        assertThat(stripe.requests).singleElement().satisfies(request -> {
            assertThat(request.amountInCents()).isEqualTo(12_550L);
            assertThat(request.auctionId()).isEqualTo(auction.id());
            assertThat(request.idempotencyKey()).isEqualTo(attempt.get("id").toString());
        });
        assertThat(attempt.get("provider_reference")).isEqualTo("pi_sim_" + attempt.get("id").toString().replace("-", ""));
    }

    @Test
    void theWinnerIsChargedOnTheirVerifiedCardAndTheAttemptKeepsIt() {
        SavedCard card = new SavedCard("cus_" + UUID.randomUUID(), "pm_" + UUID.randomUUID());

        BidPlacement winning = closeWithWinner(publish(), createBuyerWithCard(card));

        assertThat(stripe.requests).extracting(PaymentRequest::card).containsExactly(card);
        assertThat(attemptOf(winning.bid().id()))
                .containsEntry("customer_reference", card.customerReference())
                .containsEntry("payment_method_reference", card.paymentMethodReference());
    }

    @Test
    void aWinnerWithoutACardLeavesNoCardInTheAttempt() {
        BidPlacement winning = closeWithWinner(publish());

        assertThat(stripe.requests).singleElement().satisfies(request -> assertThat(request.card()).isNull());
        assertThat(attemptOf(winning.bid().id())).containsEntry("customer_reference", null)
                .containsEntry("payment_method_reference", null);
    }

    /** Stripe sends the event of a declined card on its own: it can arrive before the answer of the charge. */
    @Test
    void aDeclineReportedBeforeTheAnswerOfTheChargeFailsThePaymentOnce() {
        Auction auction = publish();
        BidPlacement winning = closeWithWinner(auction,
                createBuyerWithCard(new SavedCard("cus_" + UUID.randomUUID(), "pm_" + UUID.randomUUID())));
        // Charged again by the retry, which runs on this thread: nothing here depends on timing.
        jdbc.update("delete from payment_attempts where bid_id = ?", winning.bid().id());
        jdbc.update("update auctions set closes_at = now() - interval '1 minute' where id = ?", auction.id());
        stripe.requests.clear();
        AtomicReference<String> eventResult = new AtomicReference<>();
        stripe.beforeAnswer = request -> {
            try {
                eventResult.set(deliver(event("evt_" + UUID.randomUUID(), "payment_intent.payment_failed",
                        RecordingProvider.paymentId(request), request.attemptId(), request.amountInCents()))
                        .andReturn().getResponse().getContentAsString());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };

        chargeWinner.retryUnsentAttempts();
        chargeWinner.retryUnsentAttempts();

        assertThat(eventResult.get()).contains("APPLIED");
        assertThat(stripe.requests).hasSize(1);
        assertThat(attemptOf(winning.bid().id())).containsEntry("status", "FAILED").containsEntry("send_error", null)
                .containsEntry("provider_reference", RecordingProvider.paymentId(stripe.requests.get(0)));
        assertThat(auctionRow(auction.id())).containsEntry("outcome", "PENDING");
    }

    @Test
    void anAttemptRefusedForGoodIsStoredWithItsReasonAndNotRetried() throws Exception {
        stripe.refuseForGood = true;
        Auction auction = publish();
        BidPlacement winning = closeWithWinner(auction);
        jdbc.update("update payment_attempts set created_at = now() - interval '1 minute' where bid_id = ?",
                winning.bid().id());

        chargeWinner.retryUnsentAttempts();

        assertThat(attemptOf(winning.bid().id())).containsEntry("status", "PENDING")
                .containsEntry("send_error", "HTTP 400 parameter_unknown")
                .containsEntry("provider_reference", null);
        assertThat(stripe.requests).hasSize(1);
        mvc.perform(get("/api/auctions/{id}", auction.id()))
                .andExpect(jsonPath("$.paymentStatus").value("PENDING"));
    }

    @Test
    void aWinnerWhoseAttemptWasLostInARestartIsChargedOnceByTheRetry() {
        Auction auction = publish();
        BidPlacement winning = closeWithWinner(auction);
        jdbc.update("delete from payment_attempts where bid_id = ?", winning.bid().id());
        jdbc.update("update auctions set closes_at = now() - interval '1 minute' where id = ?", auction.id());
        stripe.requests.clear();

        chargeWinner.retryUnsentAttempts();
        chargeWinner.retryUnsentAttempts();

        assertThat(stripe.requests).singleElement().satisfies(request -> {
            assertThat(request.auctionId()).isEqualTo(auction.id());
            assertThat(request.amountInCents()).isEqualTo(12_550L);
        });
        assertThat((String) attemptOf(winning.bid().id()).get("provider_reference")).startsWith("pi_sim_");
    }

    /** BR-009: bidding is free. Even a charge asked for by mistake does nothing before the closing. */
    @Test
    void nobodyIsChargedWhileTheAuctionIsOpen() {
        Auction auction = publish();
        BidPlacement leading = bidding.place(auction.id(), createUser("Luis Buyer"),
                new NewBid(new BigDecimal("120"), "key-1"));

        chargeWinner.chargeWinner(auction.id());

        assertThat(stripe.requests).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from payment_attempts where bid_id = ?", Integer.class,
                leading.bid().id())).isZero();
    }

    @Test
    void anAuctionWithoutBidsChargesNobody() {
        Auction auction = publish();

        close(auction.id());

        assertThat(stripe.requests).isEmpty();
        assertThat(auctionRow(auction.id())).containsEntry("outcome", "CLOSED_WITHOUT_SALE");
    }

    @Test
    void aSucceededEventMovesTheAuctionFromPendingToSoldOnceEvenIfDeliveredTwice() throws Exception {
        Auction auction = publish();
        BidPlacement winning = closeWithWinner(auction);
        Map<String, Object> attempt = attemptOf(winning.bid().id());
        long closedVersion = (Long) auctionRow(auction.id()).get("version");
        assertThat(auctionRow(auction.id())).containsEntry("outcome", "PENDING");
        String eventId = "evt_" + UUID.randomUUID();
        String payload = event(eventId, "payment_intent.succeeded", (String) attempt.get("provider_reference"),
                attempt.get("id"), 12_550L);

        deliver(payload).andExpect(status().isOk()).andExpect(jsonPath("$.result").value("APPLIED"));
        deliver(payload).andExpect(status().isOk()).andExpect(jsonPath("$.result").value("DUPLICATE"));

        assertThat(auctionRow(auction.id())).containsEntry("status", "CLOSED").containsEntry("outcome", "SOLD")
                .containsEntry("version", closedVersion + 1);
        assertThat(attemptOf(winning.bid().id())).containsEntry("status", "SUCCEEDED");
        assertThat(jdbc.queryForObject("select count(*) from provider_events where event_id = ?",
                Integer.class, eventId)).isEqualTo(1);
        mvc.perform(get("/api/auctions/{id}", auction.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("SOLD"))
                .andExpect(jsonPath("$.paymentStatus").value("SUCCEEDED"))
                .andExpect(jsonPath("$.finalPrice").value(125.50));
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void aFailedEventKeepsTheAuctionPendingAndAlertsTheTeamOnce(CapturedOutput output) throws Exception {
        Auction auction = publish();
        BidPlacement winning = closeWithWinner(auction);
        Map<String, Object> attempt = attemptOf(winning.bid().id());

        String failed = event("evt_" + UUID.randomUUID(), "payment_intent.payment_failed",
                (String) attempt.get("provider_reference"), attempt.get("id"), 12_550L);
        deliver(failed).andExpect(status().isOk());
        deliver(failed).andExpect(status().isOk());

        assertThat(output.getAll()).containsOnlyOnce("Payment event CHARGE_FAILED"); // GPW-91
        assertThat(auctionRow(auction.id())).containsEntry("outcome", "PENDING");
        assertThat(attemptOf(winning.bid().id())).containsEntry("status", "FAILED");
        mvc.perform(get("/api/auctions/{id}", auction.id()))
                .andExpect(jsonPath("$.paymentStatus").value("FAILED"));
    }

    /** GPW-85, criteria 1 to 3 and 10. */
    @Test
    void aDeclinedWinnerPaysWithANewCardBeforeTheSameDeadline() throws Exception {
        String customer = "cus_" + UUID.randomUUID();
        UUID sara = createBuyerWithCard(new SavedCard(customer, "pm_" + UUID.randomUUID()));
        Auction auction = publish();
        UUID bid = closeWithWinner(auction, sara).bid().id();
        long closedVersion = (Long) auctionRow(auction.id()).get("version");

        decline(attemptOf(bid));

        Timestamp deadline = (Timestamp) attemptOf(bid).get("recovery_deadline");
        assertThat(deadline.toInstant()).isBetween(Instant.now().plus(23, ChronoUnit.HOURS),
                Instant.now().plus(24, ChronoUnit.HOURS));

        String newCard = "pm_" + UUID.randomUUID();
        deliver(cardEvent(insertRegistration(sara, null, Duration.ZERO), customer, newCard))
                .andExpect(jsonPath("$.result").value("APPLIED"));

        await().atMost(Duration.ofSeconds(10))
                .until(() -> attemptsOf(bid).get(1).get("provider_reference") != null);
        Map<String, Object> next = attemptsOf(bid).get(1);
        assertThat(next).containsEntry("status", "PENDING").containsEntry("payment_method_reference", newCard)
                .containsEntry("recovery_deadline", deadline);
        assertThat(stripe.requests).hasSize(2).extracting(PaymentRequest::amountInCents).containsOnly(12_550L);
        assertThat(auctionRow(auction.id())).containsEntry("outcome", "PENDING")
                .containsEntry("version", closedVersion + 2);
        String answer = mvc.perform(get("/api/auctions/{id}", auction.id()))
                .andExpect(jsonPath("$.paymentStatus").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        assertThat(answer).doesNotContainIgnoringCase("deadline");

        deliver(event("evt_" + UUID.randomUUID(), "payment_intent.succeeded",
                (String) next.get("provider_reference"), next.get("id"), 12_550L))
                .andExpect(jsonPath("$.result").value("APPLIED"));

        assertThat(auctionRow(auction.id())).containsEntry("outcome", "SOLD");
    }

    /** GPW-85, criteria 1, 5 and 6: the account and the bids tell the same, with the nearest deadline first. */
    @Test
    void aDeclinedWinnerSeesWhatTheyOweAndCannotBidUntilItIsPaid() throws Exception {
        UUID sara = createUser("Sara Buyer");
        Auction first = publish();
        UUID firstBid = closeWithWinner(first, sara).bid().id();
        Auction second = publish();
        UUID secondBid = closeWithWinner(second, sara).bid().id();
        me(sara).andExpect(jsonPath("$.pendingPayments").isEmpty()); // both charges are in progress
        decline(attemptOf(secondBid));
        decline(attemptOf(firstBid));

        me(sara).andExpect(jsonPath("$.pendingPayments.length()").value(2))
                .andExpect(jsonPath("$.pendingPayments[0].auctionId").value(second.id().toString()))
                .andExpect(jsonPath("$.pendingPayments[0].title").value("Vintage camera"))
                .andExpect(jsonPath("$.pendingPayments[0].amount").value(125.50))
                .andExpect(jsonPath("$.pendingPayments[0].deadline").isNotEmpty())
                .andExpect(jsonPath("$.pendingPayments[0].paymentStatus").value("FAILED"))
                .andExpect(jsonPath("$.pendingPayments[1].auctionId").value(first.id().toString()));
        Auction other = publish();
        bid(other, sara).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYMENT_PENDING"))
                .andExpect(jsonPath("$.params.auctionId").value(second.id().toString()));

        String customer = "cus_" + UUID.randomUUID();
        jdbc.update("insert into payment_customers (user_id, customer_reference, created_at) values (?, ?, now())",
                sara, customer);
        deliver(cardEvent(insertRegistration(sara, null, Duration.ZERO), customer, "pm_" + UUID.randomUUID()));
        me(sara).andExpect(jsonPath("$.pendingPayments[*].paymentStatus", contains("PENDING", "PENDING")));
        bid(other, sara).andExpect(jsonPath("$.code").value("PAYMENT_PENDING"));

        for (UUID bidId : List.of(firstBid, secondBid)) {
            await().atMost(Duration.ofSeconds(10))
                    .until(() -> attemptsOf(bidId).get(1).get("provider_reference") != null);
            Map<String, Object> next = attemptsOf(bidId).get(1);
            deliver(event("evt_" + UUID.randomUUID(), "payment_intent.succeeded",
                    (String) next.get("provider_reference"), next.get("id"), 12_550L));
        }
        me(sara).andExpect(jsonPath("$.pendingPayments").isEmpty());
        bid(other, sara).andExpect(status().isCreated());
    }

    /** GPW-80, criteria 1, 4, 6 and 7: the queries of the page explain an auction that was paid. */
    @Test
    void theAuditQueriesExplainTheBidsTheWinnerAndThePayments() throws Exception {
        UUID sara = createUser("Sara Buyer");
        Auction auction = publish();
        bid(auction, sara); // 120 is accepted: it is the first bid
        bid(auction, sara, "key-2").andExpect(status().isConflict());
        UUID winning = bidding.place(auction.id(), sara, new NewBid(new BigDecimal("125.50"), "key-3")).bid().id();
        mvc.perform(get("/api/auctions/{id}/bids", auction.id())).andExpect(jsonPath("$.length()").value(2));
        close(auction.id());
        await().atMost(Duration.ofSeconds(10))
                .until(() -> attemptOf(winning).get("provider_reference") != null);
        Map<String, Object> attempt = attemptOf(winning);
        deliver(event("evt_" + UUID.randomUUID(), "payment_intent.succeeded",
                (String) attempt.get("provider_reference"), attempt.get("id"), 12_550L));

        List<String> queries = Pattern.compile("```sql\n(.*?)```", Pattern.DOTALL)
                .matcher(Files.readString(Path.of("..", "..", "docs", "quality", "audit-queries.md")))
                .results().map(query -> query.group(1).replace(":'auction_id'", "'" + auction.id() + "'")).toList();

        assertThat(jdbc.queryForList(queries.get(0))).extracting(row -> row.get("result"))
                .containsExactly("LOST", "BID_TOO_LOW", "WON");
        assertThat(jdbc.queryForMap(queries.get(1))).containsEntry("highest_bid_id", winning)
                .containsEntry("user_id", sara).containsEntry("is_the_winner", true);
        assertThat(jdbc.queryForMap(queries.get(2))).containsEntry("user_id", sara).containsEntry("type", "CHARGE")
                .containsEntry("result", "SUCCEEDED").containsEntry("amount", new BigDecimal("125.50"));
        assertThat(jdbc.queryForList(queries.get(3))).extracting(row -> row.get("id")).doesNotContain(auction.id());
    }

    private ResultActions me(UUID user) throws Exception {
        return mvc.perform(get("/api/auth/me").with(jwt().jwt(token -> token.subject(user.toString()))))
                .andExpect(status().isOk());
    }

    private ResultActions bid(Auction auction, UUID user) throws Exception {
        return bid(auction, user, "key-1");
    }

    private ResultActions bid(Auction auction, UUID user, String key) throws Exception {
        return mvc.perform(post("/api/auctions/{id}/bids", auction.id())
                .with(jwt().jwt(token -> token.subject(user.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_BUYER")))
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content("{\"amount\": 120}"));
    }

    /** GPW-85, criterion 8. */
    @Test
    void anAuctionNobodyPaidIn24HoursClosesWithoutASaleAndKeepsItsWinner() throws Exception {
        Auction auction = publish();
        UUID bid = closeWithWinner(auction).bid().id();
        decline(attemptOf(bid));
        long declinedVersion = (Long) auctionRow(auction.id()).get("version");

        endRecovery.closeUnpaidAuctions();
        assertThat(auctionRow(auction.id())).containsEntry("outcome", "PENDING");
        jdbc.update("update payment_attempts set recovery_deadline = now() - interval '1 second' where bid_id = ?",
                bid);
        endRecovery.closeUnpaidAuctions();
        endRecovery.closeUnpaidAuctions();

        assertThat(auctionRow(auction.id())).containsEntry("version", declinedVersion + 1);
        mvc.perform(get("/api/auctions/{id}", auction.id()))
                .andExpect(jsonPath("$.outcome").value("CLOSED_WITHOUT_SALE"))
                .andExpect(jsonPath("$.paymentStatus").value("FAILED"))
                .andExpect(jsonPath("$.winner.displayName").value("Sara Buyer"));
    }

    /** GPW-85, invariant 2. */
    @Test
    void twoNewCardsAtTheSameTimeStartOnlyOneCharge() throws Exception {
        String customer = "cus_" + UUID.randomUUID();
        UUID sara = createBuyerWithCard(new SavedCard(customer, "pm_" + UUID.randomUUID()));
        UUID bid = closeWithWinner(publish(), sara).bid().id();
        decline(attemptOf(bid));
        CyclicBarrier together = new CyclicBarrier(2);

        List<CompletableFuture<Void>> events = Stream.of(Duration.ofMinutes(2), Duration.ofMinutes(1))
                .map(age -> insertRegistration(sara, null, age))
                .map(setup -> CompletableFuture.runAsync(() -> {
                    try {
                        together.await();
                        deliver(cardEvent(setup, customer, "pm_" + UUID.randomUUID()))
                                .andExpect(jsonPath("$.result").value("APPLIED"));
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                })).toList();
        events.forEach(CompletableFuture::join);

        assertThat(attemptsOf(bid)).hasSize(2);
    }

    @Test
    void aWrongMissingOrExpiredSignatureIsRejectedAndChangesNothing() throws Exception {
        Auction auction = publish();
        BidPlacement winning = closeWithWinner(auction);
        Map<String, Object> attempt = attemptOf(winning.bid().id());
        String eventId = "evt_" + UUID.randomUUID();
        String payload = event(eventId, "payment_intent.succeeded", (String) attempt.get("provider_reference"),
                attempt.get("id"), 12_550L);
        long now = Instant.now().getEpochSecond();

        deliver(payload, sign(payload, now, "whsec_someone_else")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SIGNATURE"));
        deliver(payload, null).andExpect(status().isBadRequest());
        deliver(payload, sign(payload, now - 600, WEBHOOK_SECRET)).andExpect(status().isBadRequest());
        deliver(payload.replace("12550", "100"), sign(payload, now, WEBHOOK_SECRET))
                .andExpect(status().isBadRequest());

        assertThat(auctionRow(auction.id())).containsEntry("outcome", "PENDING");
        assertThat(attemptOf(winning.bid().id())).containsEntry("status", "PENDING");
        assertThat(jdbc.queryForObject("select count(*) from provider_events where event_id = ?", Integer.class,
                eventId)).isZero();
    }

    @Test
    void anUnreadablePaymentIsNotRecordedSoStripeCanSendItAgain() throws Exception {
        Auction auction = publish();
        BidPlacement winning = closeWithWinner(auction);
        Map<String, Object> attempt = attemptOf(winning.bid().id());
        String eventId = "evt_" + UUID.randomUUID();
        String payload = event(eventId, "payment_intent.succeeded", (String) attempt.get("provider_reference"),
                attempt.get("id"), 12_550L);

        deliver(payload.replace("12550", "\"not a number\"")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));

        assertThat(jdbc.queryForObject("select count(*) from provider_events where event_id = ?", Integer.class,
                eventId)).isZero();
        assertThat(attemptOf(winning.bid().id())).containsEntry("status", "PENDING");

        deliver(payload).andExpect(status().isOk()).andExpect(jsonPath("$.result").value("APPLIED"));
        assertThat(auctionRow(auction.id())).containsEntry("outcome", "SOLD");
    }

    @Test
    void anUnreadableEventOfATypeThePlatformDoesNotHandleIsStillAcknowledged() throws Exception {
        String payload = event("evt_" + UUID.randomUUID(), "payment_intent.created", "pi_unknown", UUID.randomUUID(),
                12_550L);

        deliver(payload.replace("12550", "\"not a number\"")).andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("IGNORED"));
    }

    @Test
    void anEventForAPaymentThePlatformDidNotCreateIsAcknowledgedAndChangesNothing() throws Exception {
        deliver(event("evt_" + UUID.randomUUID(), "payment_intent.succeeded", "pi_unknown", UUID.randomUUID(),
                12_550L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("IGNORED"));
    }
}
