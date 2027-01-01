package com.liveauctions.api.auction.adapter.out.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.auction.application.port.in.CloseAuctionUseCase;
import com.liveauctions.api.auction.application.port.in.GetAuditTrailUseCase;
import com.liveauctions.api.auction.application.port.in.PlaceBidUseCase;
import com.liveauctions.api.auction.application.port.in.PublishAuctionUseCase;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionNotFoundException;
import com.liveauctions.api.auction.domain.AuditEvent;
import com.liveauctions.api.auction.domain.AuditReport;
import com.liveauctions.api.auction.domain.BidTooLowException;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.auction.domain.NewBid;
import com.liveauctions.api.payment.application.port.in.ConfirmPaymentUseCase;
import com.liveauctions.api.payment.application.port.in.EndRecoveryUseCase;
import com.liveauctions.api.payment.application.port.out.PaymentNotifications;
import com.liveauctions.api.payment.application.port.out.PaymentProvider;
import com.liveauctions.api.payment.domain.PaymentRequest;
import com.liveauctions.api.payment.domain.ProviderEvent;
import com.liveauctions.api.shared.security.TestKeycloak;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoCollection;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** GPW-149 in the complete API, against PostgreSQL and MongoDB in Docker and a simulated Stripe. */
@SpringBootTest(properties = "app.closing.enabled=false")
@Import({TestcontainersConfiguration.class, AuditTrailIntegrationTest.SimulatedStripe.class})
@Testcontainers
@AutoConfigureMockMvc
@DirtiesContext
class AuditTrailIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class SimulatedStripe {

        @Bean
        @Primary
        PaymentProvider simulatedStripe() {
            return new PaymentProvider() {
                @Override
                public boolean isEnabled() {
                    return true;
                }

                @Override
                public String createPayment(PaymentRequest request) {
                    return "pi_sim_" + request.idempotencyKey();
                }
            };
        }
    }

    @Container
    private static final GenericContainer<?> MONGO = new GenericContainer<>("mongo:8.0").withExposedPorts(27017);

    private static final TestKeycloak keycloak = new TestKeycloak();

    @DynamicPropertySource
    static void useMongoDb(DynamicPropertyRegistry registry) {
        registry.add("app.mongodb.uri", AuditTrailIntegrationTest::uri);
        registry.add("app.staff.issuer", () -> TestKeycloak.ISSUER);
        registry.add("app.staff.jwks-url", keycloak::jwksUrl);
    }

    private static String uri() {
        return "mongodb://" + MONGO.getHost() + ":" + MONGO.getMappedPort(27017) + "/live_auctions";
    }

    @Autowired
    private PublishAuctionUseCase publishing;

    @Autowired
    private PlaceBidUseCase bidding;

    @Autowired
    private CloseAuctionUseCase closing;

    @Autowired
    private ConfirmPaymentUseCase payments;

    @Autowired
    private EndRecoveryUseCase endRecovery;

    @Autowired
    private PaymentNotifications notifications;

    @Autowired
    private GetAuditTrailUseCase auditTrail;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc http;

    private MongoClient reader;
    private MongoCollection<Document> saved;

    @BeforeEach
    void setUp() {
        reader = MongoClients.create(uri());
        saved = reader.getDatabase("live_auctions").getCollection("audit_events");
    }

    @AfterEach
    void tearDown() {
        reader.close();
    }

    @Test
    void aPaidAuctionHasOneEventForEachMomentInOrder() {
        Auction auction = publish();
        UUID luis = createUser("Luis Buyer");
        UUID sara = createUser("Sara Buyer");
        UUID losing = bid(auction, luis, "120");
        assertThatThrownBy(() -> bid(auction, sara, "120")).isInstanceOf(BidTooLowException.class);
        UUID winning = bid(auction, sara, "125.5");
        close(auction);
        UUID attempt = sentAttemptOf(winning, 1);

        confirm(ProviderEvent.PAYMENT_SUCCEEDED, attempt);

        List<Document> trail = trailOf(auction);
        assertThat(trail).extracting(event -> event.getString("type")).containsExactly("AUCTION_PUBLISHED",
                "BID_ACCEPTED", "BID_REJECTED", "BID_ACCEPTED", "AUCTION_CLOSED", "PAYMENT_CHANGED", "SALE_DECIDED");
        assertThat(trail).extracting(event -> event.getLong("version")).containsExactly(1L, 2L, null, 3L, 4L, 5L, 5L);
        assertThat(trail.get(1)).containsEntry("_id", auction.id() + ":BID_ACCEPTED:" + losing);
        assertThat(detail(trail, 0)).containsEntry("startingPrice", "120.00").containsKeys("sellerId", "closesAt");
        assertThat(trail.get(2)).containsEntry("_id", auction.id() + ":BID_REJECTED:" + jdbc.queryForObject(
                "select id from rejected_bids where auction_id = ?", UUID.class, auction.id()));
        assertThat(detail(trail, 2)).containsOnly(entry("userId", sara), entry("amount", "120.00"),
                entry("reason", "BID_TOO_LOW"));
        assertThat(detail(trail, 3)).containsOnly(entry("bidId", winning), entry("userId", sara),
                entry("amount", "125.50"));
        assertThat(detail(trail, 4)).containsOnly(entry("winnerId", sara), entry("winnerBidId", winning),
                entry("finalPrice", "125.50"));
        assertThat(detail(trail, 5)).containsOnly(entry("bidId", winning), entry("attempt", 1),
                entry("status", "SUCCEEDED"), entry("amount", "125.50"));
        assertThat(detail(trail, 6)).containsOnly(entry("outcome", "SOLD"));

        // The same news again, as from another instance: nothing changes.
        notifications.paymentChanged(auction.id());
        assertThat(trailOf(auction)).isEqualTo(trail);

        AuditReport report = auditTrail.auditTrailOf(auction.id());
        assertThat(report.complete()).isTrue();
        assertThat(report.events()).extracting(AuditEvent::id)
                .containsExactlyElementsOf(trail.stream().map(event -> event.getString("_id")).toList());
        assertThat(report.events().get(4).detail()).isEqualTo(detail(trail, 4));

        // Criterion 5: without any one of its events, the trail is not complete. It says nothing about rejected bids.
        for (Document event : trail) {
            saved.deleteOne(event);
            assertThat(auditTrail.auditTrailOf(auction.id()).complete()).as(event.getString("_id"))
                    .isEqualTo(event.getString("type").equals("BID_REJECTED"));
            saved.insertOne(event);
        }

        // Invariant 3: ids only.
        assertThat(trail.toString()).doesNotContain("Buyer", "Seller", "@test.local", "pi_sim_");
    }

    @Test
    void anAuctionWithoutBidsEndsWithoutASale() {
        Auction auction = publish();

        close(auction);

        List<Document> trail = trailOf(auction);
        assertThat(trail).extracting(event -> event.getString("type"))
                .containsExactly("AUCTION_PUBLISHED", "AUCTION_CLOSED", "SALE_DECIDED");
        assertThat(detail(trail, 1)).isEmpty();
        assertThat(detail(trail, 2)).containsOnly(entry("outcome", "CLOSED_WITHOUT_SALE"));
        assertThat(auditTrail.auditTrailOf(auction.id()).complete()).isTrue();
        saved.deleteOne(trail.get(2));
        assertThat(auditTrail.auditTrailOf(auction.id()).complete()).isFalse();
    }

    /** GPW-85 declines an attempt and starts the next one before anyone is told: one call must bring both. */
    @Test
    void aDeclinedAttemptAndTheNextOneAreBothInTheTrail() {
        Auction auction = publish();
        UUID sara = createUser("Sara Buyer");
        UUID winning = bid(auction, sara, "125.5");
        close(auction);
        UUID declined = sentAttemptOf(winning, 1);
        saveCard(sara);

        confirm(ProviderEvent.PAYMENT_FAILED, declined);

        List<Document> trail = trailOf(auction);
        assertThat(trail).extracting(event -> event.getString("type")).containsExactlyInAnyOrder("AUCTION_PUBLISHED",
                "BID_ACCEPTED", "AUCTION_CLOSED", "PAYMENT_CHANGED", "PAYMENT_CHANGED");
        Document first = payment(trail, 1, "FAILED");
        Document next = payment(trail, 2, "PENDING");

        // An attempt that has no answer yet is not a missing event.
        saved.deleteOne(next);
        assertThat(auditTrail.auditTrailOf(auction.id()).complete()).isTrue();
        saved.deleteOne(first);
        assertThat(auditTrail.auditTrailOf(auction.id()).complete()).isFalse();
        saved.insertMany(List.of(first, next));

        confirm(ProviderEvent.PAYMENT_SUCCEEDED, sentAttemptOf(winning, 2));

        trail = trailOf(auction);
        assertThat(payment(trail, 2, "SUCCEEDED")).isNotNull();
        assertThat(detail(trail, trail.size() - 1)).containsOnly(entry("outcome", "SOLD"));
        assertThat(auditTrail.auditTrailOf(auction.id()).complete()).isTrue();
    }

    /** Criterion 8, with the job of GPW-89 that ends the 24 hours. */
    @Test
    void aPurchaseThatNobodyPaidInTimeEndsWithoutASale() {
        Auction auction = publish();
        UUID winning = bid(auction, createUser("Sara Buyer"), "125.5");
        close(auction);
        confirm(ProviderEvent.PAYMENT_FAILED, sentAttemptOf(winning, 1));
        assertThat(trailOf(auction)).extracting(event -> event.getString("type")).doesNotContain("SALE_DECIDED");
        jdbc.update("update payment_attempts set recovery_deadline = ? where bid_id = ?", now(), winning);

        endRecovery.closeUnpaidAuctions();

        List<Document> trail = trailOf(auction);
        assertThat(trail).extracting(event -> event.getString("type")).containsExactly("AUCTION_PUBLISHED",
                "BID_ACCEPTED", "AUCTION_CLOSED", "PAYMENT_CHANGED", "SALE_DECIDED");
        assertThat(detail(trail, 3)).contains(entry("attempt", 1), entry("status", "FAILED"));
        assertThat(detail(trail, 4)).containsOnly(entry("outcome", "CLOSED_WITHOUT_SALE"));
        assertThat(auditTrail.auditTrailOf(auction.id()).complete()).isTrue();
        saved.deleteOne(trail.get(4));
        assertThat(auditTrail.auditTrailOf(auction.id()).complete()).isFalse();
    }

    /** Criterion 6: the contract of the route, for the staff only. */
    @Test
    void theStaffReadsTheTrailInTheirRoute() throws Exception {
        Auction auction = publish();
        UUID sara = createUser("Sara Buyer");
        UUID bid = bid(auction, sara, "120");
        assertThatThrownBy(() -> bid(auction, sara, "120")).isInstanceOf(BidTooLowException.class);
        trailOf(auction);
        String route = "/api/admin/auctions/" + auction.id() + "/audit";

        http.perform(get(route).header("Authorization", "Bearer " + keycloak.adminToken()))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"auctionId": "%s", "complete": true, "events": [
                          {"type": "AUCTION_PUBLISHED", "at": "%s", "version": 1,
                           "detail": {"sellerId": "%s", "startingPrice": "120.00", "closesAt": "%s"}},
                          {"type": "BID_ACCEPTED", "version": 2,
                           "detail": {"bidId": "%s", "userId": "%s", "amount": "120.00"}},
                          {"type": "BID_REJECTED", "version": null,
                           "detail": {"userId": "%s", "amount": "120.00", "reason": "BID_TOO_LOW"}}]}
                        """.formatted(auction.id(), auction.createdAt().truncatedTo(ChronoUnit.MILLIS),
                        auction.seller().id(), auction.closesAt(), bid, sara, sara)))
                .andExpect(jsonPath("$.events[0].id").doesNotExist());
        saved.deleteOne(new Document("_id", auction.id() + ":BID_ACCEPTED:" + bid));
        http.perform(get(route).header("Authorization", "Bearer " + keycloak.adminToken()))
                .andExpect(jsonPath("$.complete").value(false));

        http.perform(get("/api/admin/auctions/" + UUID.randomUUID() + "/audit")
                .header("Authorization", "Bearer " + keycloak.adminToken())).andExpect(status().isNotFound());
        http.perform(get(route)).andExpect(status().isUnauthorized());
    }

    @Test
    void anUnknownAuctionHasNoTrail() {
        assertThatThrownBy(() -> auditTrail.auditTrailOf(UUID.randomUUID())).isInstanceOf(AuctionNotFoundException.class);
    }

    /** One thread writes the events in turn: when a later one is there, all the ones of this auction are too. */
    private List<Document> trailOf(Auction auction) {
        String last = publish().id() + ":AUCTION_PUBLISHED";
        await().until(() -> saved.countDocuments(new Document("_id", last)) == 1);
        return saved.find(new Document("auctionId", auction.id().toString()))
                .sort(new Document("at", 1).append("version", 1).append("_id", 1)).into(new ArrayList<>());
    }

    private static Document detail(List<Document> trail, int position) {
        return trail.get(position).get("detail", Document.class);
    }

    private static java.util.Map.Entry<String, Object> entry(String name, Object value) {
        return java.util.Map.entry(name, value.toString());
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
        return publishing.publish(createUser("Ana Seller"), new NewAuction("Vintage camera", "Good condition",
                Category.CAMERAS, new BigDecimal("120"), Instant.now().plus(2, ChronoUnit.HOURS), null), null).auction();
    }

    private UUID bid(Auction auction, UUID bidder, String amount) {
        return bidding.place(auction.id(), bidder, new NewBid(new BigDecimal(amount), UUID.randomUUID().toString()))
                .bid().id();
    }

    /** PostgreSQL rounds to microseconds. Rounded up, this moment is still in the future for the job that runs next. */
    private static Timestamp now() {
        return Timestamp.from(Instant.now().truncatedTo(ChronoUnit.MICROS));
    }

    private void close(Auction auction) {
        jdbc.update("update auctions set closes_at = ? where id = ?", now(), auction.id());
        closing.closeDueAuctions();
    }

    /** The charge runs on its own thread: wait until the simulated Stripe has answered. */
    private UUID sentAttemptOf(UUID bidId, int number) {
        String sent = """
                select id from payment_attempts
                where bid_id = ? and attempt_number = ? and provider_reference is not null
                """;
        await().until(() -> !jdbc.queryForList(sent, UUID.class, bidId, number).isEmpty());
        return jdbc.queryForObject(sent, UUID.class, bidId, number);
    }

    /** A verified card of this user, so a declined purchase is charged again at once. */
    private void saveCard(UUID user) {
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("insert into payment_customers (user_id, customer_reference, created_at) values (?, ?, ?)",
                user, "cus_" + user, now);
        jdbc.update("""
                insert into card_registrations (id, user_id, setup_reference, payment_method_reference, created_at, verified_at)
                values (?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), user, "seti_" + user, "pm_" + user, now, now);
    }

    private static Document payment(List<Document> trail, int attempt, String status) {
        return trail.stream().filter(event -> event.getString("_id").endsWith(":" + attempt + ":" + status))
                .findFirst().orElseThrow();
    }

    private void confirm(String type, UUID attempt) {
        assertThat(payments.confirm(new ProviderEvent("evt_" + UUID.randomUUID(), type, "pi_sim_" + attempt, attempt,
                12_550L, "usd"))).isEqualTo(ConfirmPaymentUseCase.Confirmation.APPLIED);
    }
}
