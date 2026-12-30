package com.liveauctions.api.auction.adapter.out.n8n;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.auction.application.port.in.CloseAuctionUseCase;
import com.liveauctions.api.auction.application.port.in.PlaceBidUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.auction.domain.NewBid;
import com.liveauctions.api.payment.application.port.out.PaymentNotifications;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistrar;

/** GPW-154, criteria 1 to 4: a real close, with PostgreSQL in Docker, calls the webhook once. */
@SpringBootTest(properties = {"app.closing.enabled=false", "app.n8n.webhook-token=the-token"})
@Import({TestcontainersConfiguration.class, N8nClosingNoticesIntegrationTest.Webhook.class})
class N8nClosingNoticesIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class Webhook {

        @Bean
        FakeN8n fakeN8n() throws IOException {
            return new FakeN8n();
        }

        @Bean
        DynamicPropertyRegistrar webhookAddress(FakeN8n n8n) {
            return registry -> registry.add("app.n8n.webhook-url", n8n::webhook);
        }
    }

    @Autowired
    private FakeN8n n8n;

    @Autowired
    private CloseAuctionUseCase closing;

    @Autowired
    private PlaceBidUseCase bidding;

    @Autowired
    private AuctionRepository auctions;

    @Autowired
    private PaymentNotifications payments;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void forgetTheCalls() {
        n8n.calls.clear();
        n8n.frozen = false;
    }

    @Test
    void aCloseWithBidsSendsTheAddressesOfTheSellerAndTheWinner() {
        Auction auction = publish("ana");
        bidding.place(auction.id(), user("luis"), new NewBid(new BigDecimal("120"), "key-1"));
        bidding.place(auction.id(), user("sara"), new NewBid(new BigDecimal("125.50"), "key-1"));

        close(auction.id());

        Map<String, Object> body = JsonPath.read(callsAbout(auction.id(), 1).get(0).body(), "$");
        assertThat(body).containsEntry("outcome", "WITH_WINNER").containsEntry("finalPrice", "125.50")
                .containsEntry("seller", Map.of("name", "ana", "email", emailOf("ana")))
                .containsEntry("winner", Map.of("name", "sara", "email", emailOf("sara")));
    }

    @Test
    void aCloseWithoutBidsSendsOnlyTheSeller() {
        Auction auction = publish("ana");

        close(auction.id());

        Map<String, Object> body = JsonPath.read(callsAbout(auction.id(), 1).get(0).body(), "$");
        assertThat(body).containsEntry("outcome", "WITHOUT_BIDS").containsEntry("winner", null)
                .containsEntry("seller", Map.of("name", "ana", "email", emailOf("ana")));
    }

    @Test
    void aSecondRunOrAPaymentThatChangesSendsNothingElse() {
        Auction auction = publish("ana");
        bidding.place(auction.id(), user("luis"), new NewBid(new BigDecimal("120"), "key-1"));
        close(auction.id());
        callsAbout(auction.id(), 1);

        closing.closeDueAuctions();
        payments.paymentChanged(auction.id()); // sends the status to the screens again

        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(3))
                .until(() -> callsAbout(auction.id()).size() == 1);
    }

    @Test
    void anN8nThatDoesNotAnswerDoesNotDelayTheCloses() {
        n8n.frozen = true;
        List<Auction> due = List.of(publish("ana"), publish("ana"), publish("ana"));
        due.forEach(auction -> makeDue(auction.id()));

        Instant start = Instant.now();
        int closed = closing.closeDueAuctions();

        // One attempt waits 2 seconds for its answer, so three of them inside the run would take 6.
        assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(2));
        assertThat(closed).isGreaterThanOrEqualTo(3);
        assertThat(due).allSatisfy(auction -> assertThat(auctions.findById(auction.id()).orElseThrow().status())
                .isEqualTo(AuctionStatus.CLOSED));
    }

    private List<FakeN8n.Call> callsAbout(UUID auctionId) {
        return n8n.calls.stream().filter(call -> call.body().contains(auctionId.toString())).toList();
    }

    private List<FakeN8n.Call> callsAbout(UUID auctionId, int expected) {
        await().atMost(Duration.ofSeconds(10)).until(() -> callsAbout(auctionId).size() == expected);
        return callsAbout(auctionId);
    }

    private final Map<String, UUID> users = new HashMap<>();

    private UUID user(String name) {
        return users.computeIfAbsent(name, key -> {
            UUID id = UUID.randomUUID();
            jdbc.update("""
                    insert into users (id, email, password_hash, display_name, city)
                    values (?, ?, 'not-a-real-hash', ?, 'Quito')
                    """, id, id + "@test.local", name);
            return id;
        });
    }

    private String emailOf(String name) {
        return user(name) + "@test.local";
    }

    private Auction publish(String seller) {
        return auctions.create(user(seller), new NewAuction("Vintage camera", "Good condition", Category.CAMERAS,
                new BigDecimal("120"), Instant.now().plus(2, ChronoUnit.HOURS), null));
    }

    private void makeDue(UUID auctionId) {
        jdbc.update("update auctions set closes_at = now() - interval '1 second' where id = ?", auctionId);
    }

    private void close(UUID auctionId) {
        makeDue(auctionId);
        closing.closeDueAuctions();
    }
}
