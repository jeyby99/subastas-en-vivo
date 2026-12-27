package com.liveauctions.api.payment.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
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
import com.liveauctions.api.payment.application.port.out.PaymentProvider;
import com.liveauctions.api.payment.application.port.out.PaymentProviderException;
import com.liveauctions.api.payment.domain.PaymentRequest;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        stripe.requests.clear();
        stripe.refuseForGood = false;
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
        bidding.place(auction.id(), createUser("Luis Buyer"), new NewBid(new BigDecimal("120"), "key-1"));
        BidPlacement winning = bidding.place(auction.id(), createUser("Sara Buyer"),
                new NewBid(new BigDecimal("125.50"), "key-1"));
        close(auction.id());
        // The charge runs on its own thread: wait until the simulated Stripe has answered.
        await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.queryForObject("""
                select count(*) from payment_attempts
                where bid_id = ? and (provider_reference is not null or send_error is not null)
                """, Integer.class, winning.bid().id()) == 1);
        return winning;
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

    /** The header Stripe sends: t=timestamp,v1=HMAC-SHA256(secret, timestamp + "." + body). */
    private static String sign(String payload, long timestamp, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] digest = mac.doFinal((timestamp + "." + payload).getBytes(StandardCharsets.UTF_8));
        return "t=" + timestamp + ",v1=" + HexFormat.of().formatHex(digest);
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
    void aFailedEventKeepsTheAuctionPending() throws Exception {
        Auction auction = publish();
        BidPlacement winning = closeWithWinner(auction);
        Map<String, Object> attempt = attemptOf(winning.bid().id());

        deliver(event("evt_" + UUID.randomUUID(), "payment_intent.payment_failed",
                (String) attempt.get("provider_reference"), attempt.get("id"), 12_550L))
                .andExpect(status().isOk());

        assertThat(auctionRow(auction.id())).containsEntry("outcome", "PENDING");
        assertThat(attemptOf(winning.bid().id())).containsEntry("status", "FAILED");
        mvc.perform(get("/api/auctions/{id}", auction.id()))
                .andExpect(jsonPath("$.paymentStatus").value("FAILED"));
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
