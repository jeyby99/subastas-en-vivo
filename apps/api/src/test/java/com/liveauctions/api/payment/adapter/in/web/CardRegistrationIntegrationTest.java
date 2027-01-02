package com.liveauctions.api.payment.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.payment.application.port.out.CardProvider;
import com.liveauctions.api.payment.application.port.out.PaymentCards;
import com.liveauctions.api.payment.application.port.out.PaymentProviderException;
import com.liveauctions.api.payment.domain.CardRegistration;
import com.liveauctions.api.payment.domain.CardSetup;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * GPW-237, criteria 1, 2, 4, 5 and 9, against PostgreSQL: the registration, the signed events in any
 * order, and what GET /api/auth/me answers. Stripe is simulated; no network calls.
 */
@SpringBootTest(properties = {
        "app.closing.enabled=false",
        "app.stripe.webhook-secret=" + CardRegistrationIntegrationTest.WEBHOOK_SECRET})
@Import({TestcontainersConfiguration.class, CardRegistrationIntegrationTest.SimulatedStripe.class})
class CardRegistrationIntegrationTest {

    /** A made-up secret for these tests only. */
    static final String WEBHOOK_SECRET = "whsec_test_only_not_a_real_secret";

    @TestConfiguration(proxyBeanMethods = false)
    static class SimulatedStripe {

        @Bean
        @Primary
        SimulatedCards simulatedCards() {
            return new SimulatedCards();
        }
    }

    /** Like Stripe: the same user gives the same Customer, and each registration a new SetupIntent. */
    static class SimulatedCards implements CardProvider {

        final List<UUID> customerCalls = new CopyOnWriteArrayList<>();
        volatile boolean down;
        /** When set, the calls that create a customer wait for each other. */
        volatile CyclicBarrier together;

        @Override
        public boolean isEnabled() {
            return true;
        }

        @Override
        public String createCustomer(UUID userId) {
            if (down) {
                throw new PaymentProviderException("simulated timeout", null);
            }
            customerCalls.add(userId);
            if (together != null) {
                waitFor(together);
            }
            return "cus_" + userId;
        }

        @Override
        public CardSetup startRegistration(UUID registrationId, String customerReference) {
            return new CardSetup("seti_" + registrationId, "seti_" + registrationId + "_secret_x", "pk_test_simulated");
        }
    }

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private SimulatedCards stripe;

    @Autowired
    private PaymentCards cards;

    @Autowired
    private Transactions transactions;

    @Autowired
    private AuctionRepository auctions;

    private MockMvc mvc;
    private UUID user;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        stripe.customerCalls.clear();
        stripe.down = false;
        stripe.together = null;
        user = createUser();
    }

    private static void waitFor(CyclicBarrier together) {
        try {
            together.await();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private UUID createUser() {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into users (id, email, password_hash, display_name, city)
                values (?, ?, 'not-a-real-hash', 'Sara Buyer', 'Quito')
                """, id, id + "@test.local");
        return id;
    }

    private ResultActions requestRegistration(UUID userId) throws Exception {
        return mvc.perform(post("/api/payments/card-registrations").with(jwt().jwt(t -> t.subject(userId.toString()))));
    }

    /** Starts a registration and returns the SetupIntent id, read from its client secret as Stripe.js does. */
    private String start(UUID userId) throws Exception {
        String body = requestRegistration(userId).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.<String>read(body, "$.clientSecret").replaceAll("_secret_.*", "");
    }

    private static String event(String eventId, String setupIntent, UUID customerOf, String card) {
        return """
                {"id":"%s","object":"event","api_version":"2025-01-27.acacia","created":%d,"type":"setup_intent.succeeded",
                 "data":{"object":{"id":"%s","object":"setup_intent","customer":"cus_%s","payment_method":"%s",
                 "status":"succeeded","usage":"off_session"}}}
                """.formatted(eventId, Instant.now().getEpochSecond(), setupIntent, customerOf, card);
    }

    private static String newEventId() {
        return "evt_" + UUID.randomUUID();
    }

    private ResultActions deliver(String payload, String secret) throws Exception {
        return mvc.perform(post("/api/webhooks/stripe").contentType(MediaType.APPLICATION_JSON).content(payload)
                .header("Stripe-Signature", StripeSignatures.sign(payload, Instant.now().getEpochSecond(), secret)));
    }

    private void deliver(String payload, String result, int httpStatus) throws Exception {
        deliver(payload, WEBHOOK_SECRET).andExpect(status().is(httpStatus)).andExpect(jsonPath("$.result").value(result));
    }

    private void expectCardVerified(UUID userId, boolean expected) throws Exception {
        mvc.perform(get("/api/auth/me").with(jwt().jwt(t -> t.subject(userId.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cardVerified").value(expected));
    }

    private int count(String table, UUID userId) {
        return jdbc.queryForObject("select count(*) from " + table + " where user_id = ?", Integer.class, userId);
    }

    /** The card in use, with the rule of V4__payment_cards.sql. */
    private String cardInUse(UUID userId) {
        return jdbc.queryForList("""
                select payment_method_reference from card_registrations
                where user_id = ? and verified_at is not null order by created_at desc limit 1
                """, String.class, userId).stream().findFirst().orElse(null);
    }

    @Test
    void aSignedInUserGetsWhatTheFormNeedsAndNothingIsVerifiedYet() throws Exception {
        requestRegistration(user)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$.clientSecret").isNotEmpty())
                .andExpect(jsonPath("$.publishableKey").value("pk_test_simulated"));

        expectCardVerified(user, false);
        assertThat(cardInUse(user)).isNull();
    }

    @Test
    void theClientSecretIsNotSaved() throws Exception {
        start(user);

        assertThat(jdbc.queryForMap("select * from card_registrations where user_id = ?", user).values())
                .noneMatch(value -> String.valueOf(value).contains("_secret_"));
    }

    /** BR-014: only the provider's ids are saved. A new column here has to be checked against that rule. */
    @Test
    void thePaymentTablesHaveNoPlaceForTheDataOfACard() {
        assertThat(jdbc.queryForList("""
                select table_name || '.' || column_name from information_schema.columns
                where table_schema = current_schema()
                  and table_name in ('payment_customers', 'card_registrations', 'payment_attempts')
                """, String.class)).containsExactlyInAnyOrder(
                "payment_customers.user_id", "payment_customers.customer_reference", "payment_customers.created_at",
                "card_registrations.id", "card_registrations.user_id", "card_registrations.setup_reference",
                "card_registrations.payment_method_reference", "card_registrations.created_at",
                "card_registrations.verified_at",
                "payment_attempts.id", "payment_attempts.bid_id", "payment_attempts.attempt_number",
                "payment_attempts.status", "payment_attempts.amount", "payment_attempts.currency",
                "payment_attempts.customer_reference", "payment_attempts.payment_method_reference",
                "payment_attempts.provider_reference", "payment_attempts.recovery_deadline",
                "payment_attempts.send_error",
                "payment_attempts.created_at", "payment_attempts.updated_at");
    }

    @Test
    void withoutATokenNothingStarts() throws Exception {
        mvc.perform(post("/api/payments/card-registrations"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        assertThat(stripe.customerCalls).isEmpty();
    }

    @Test
    void whenStripeDoesNotAnswerTheUserGets503AndNothingIsSaved() throws Exception {
        stripe.down = true;

        requestRegistration(user).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("PAYMENTS_UNAVAILABLE"));

        assertThat(count("payment_customers", user)).isZero();
        assertThat(count("card_registrations", user)).isZero();
    }

    @Test
    void twoFirstRegistrationsAtTheSameTimeKeepOneCustomer() throws Exception {
        stripe.together = new CyclicBarrier(2);
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            Callable<String> registration = () -> start(user);
            List<Future<String>> started = threads.invokeAll(List.of(registration, registration));
            assertThat(started.get(0).get()).isNotEqualTo(started.get(1).get());
        } finally {
            threads.shutdownNow();
        }

        assertThat(stripe.customerCalls).hasSize(2);
        assertThat(count("payment_customers", user)).isEqualTo(1);
        assertThat(count("card_registrations", user)).isEqualTo(2);
    }

    /** The error needs the two inserts in the same instant, so the test above finds it only sometimes. */
    @Test
    void manySimultaneousFirstRegistrationsAreAllSaved() throws Exception {
        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (int round = 0; round < 200; round++) {
                UUID buyer = createUser();
                CyclicBarrier together = new CyclicBarrier(threads);
                Callable<Void> save = () -> {
                    UUID id = UUID.randomUUID();
                    CardRegistration registration =
                            new CardRegistration(id, buyer, "cus_" + buyer, "seti_" + id, Instant.now());
                    return transactions.inTransaction(() -> {
                        waitFor(together);
                        cards.save(registration);
                        return null;
                    });
                };
                for (Future<Void> saved : pool.invokeAll(Collections.nCopies(threads, save))) {
                    saved.get();
                }
                assertThat(count("payment_customers", buyer)).isEqualTo(1);
                assertThat(count("card_registrations", buyer)).isEqualTo(threads);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /** GPW-66, BR-001: the same bid is refused, and accepted after the signed event. The refusal is in the record. */
    @Test
    void aBidNeedsAVerifiedCard() throws Exception {
        UUID auction = auctions.create(createUser(), new NewAuction("Vintage camera", "Good condition", Category.CAMERAS,
                new BigDecimal("120"), Instant.now().plus(Duration.ofHours(2)), null)).id();
        String setup = start(user); // a registration that is not confirmed is not enough

        bid(auction).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CARD_REQUIRED"))
                .andExpect(jsonPath("$.params").isEmpty());
        assertThat(jdbc.queryForList("select reason from rejected_bids where user_id = ?", String.class, user))
                .containsExactly("CARD_REQUIRED");

        deliver(event(newEventId(), setup, user, "pm_" + UUID.randomUUID()), "APPLIED", 200);
        bid(auction).andExpect(status().isCreated());
    }

    private ResultActions bid(UUID auctionId) throws Exception {
        return mvc.perform(post("/api/auctions/{id}/bids", auctionId)
                .with(jwt().jwt(token -> token.subject(user.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_BUYER")))
                .header("Idempotency-Key", "key-1")
                .contentType(MediaType.APPLICATION_JSON).content("{\"amount\": 120}"));
    }

    @Test
    void theSignedEventSavesTheCardOnceAndVerifiesOnlyItsUser() throws Exception {
        UUID other = createUser();
        start(other);
        String payload = event(newEventId(), start(user), user, "pm_first");

        deliver(payload, "APPLIED", 200);
        deliver(payload, "DUPLICATE", 200);

        assertThat(cardInUse(user)).isEqualTo("pm_first");
        expectCardVerified(user, true);
        expectCardVerified(other, false);
    }

    @Test
    void aWrongSignatureVerifiesNobody() throws Exception {
        String eventId = newEventId();

        deliver(event(eventId, start(user), user, "pm_first"), "whsec_someone_else")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SIGNATURE"));

        expectCardVerified(user, false);
        assertThat(jdbc.queryForObject("select count(*) from provider_events where event_id = ?", Integer.class,
                eventId)).isZero();
    }

    @Test
    void aSetupThePlatformDidNotStartOrTheCustomerOfAnotherUserChangeNothing() throws Exception {
        UUID other = createUser();
        start(other);
        String setup = start(user);

        deliver(event(newEventId(), "seti_unknown", user, "pm_first"), "IGNORED", 200);
        deliver(event(newEventId(), setup, other, "pm_first"), "IGNORED", 200);

        expectCardVerified(user, false);
        expectCardVerified(other, false);
    }

    @Test
    void theRegistrationThatStartedLastWinsWhateverTheOrderOfTheEvents() throws Exception {
        String first = start(user);
        String second = start(user);

        deliver(event(newEventId(), second, user, "pm_second"), "APPLIED", 200);
        deliver(event(newEventId(), first, user, "pm_first"), "APPLIED", 200);

        assertThat(cardInUse(user)).isEqualTo("pm_second");
    }

    @Test
    void aRegistrationThatIsNeverConfirmedDoesNotRemoveTheVerifiedCard() throws Exception {
        deliver(event(newEventId(), start(user), user, "pm_first"), "APPLIED", 200);

        start(user);

        assertThat(cardInUse(user)).isEqualTo("pm_first");
        expectCardVerified(user, true);
    }

    @Test
    void aCardEventThatCannotBeReadIsNotRecordedSoStripeCanSendItAgain() throws Exception {
        String payload = event(newEventId(), start(user), user, "pm_first");

        deliver(payload.replace("\"object\":\"setup_intent\"", "\"object\":\"payment_intent\""), WEBHOOK_SECRET)
                .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
        expectCardVerified(user, false);

        deliver(payload, "APPLIED", 200);
        expectCardVerified(user, true);
    }
}
