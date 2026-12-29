package com.liveauctions.api.auction.adapter.out.cache;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.auction.application.port.in.CloseAuctionUseCase;
import com.liveauctions.api.auction.application.port.in.PlaceBidUseCase;
import com.liveauctions.api.auction.application.port.in.PublishAuctionUseCase;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.auction.domain.NewBid;
import com.liveauctions.api.payment.application.port.out.PaymentNotifications;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** GPW-148 in the complete API, over HTTP: what the cache answers, what clears it and what happens without it. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "app.closing.enabled=false")
@Import(TestcontainersConfiguration.class)
@Testcontainers
@DirtiesContext
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AuctionCacheIntegrationTest {

    @Container
    private static final GenericContainer<?> VALKEY =
            new GenericContainer<>("valkey/valkey:8-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void useValkey(DynamicPropertyRegistry registry) {
        registry.add("app.valkey.url", () -> "redis://" + VALKEY.getHost() + ":" + VALKEY.getMappedPort(6379));
    }

    @Autowired
    private PublishAuctionUseCase publishing;

    @Autowired
    private PlaceBidUseCase bidding;

    @Autowired
    private CloseAuctionUseCase closing;

    @Autowired
    private PaymentNotifications payments;

    @Autowired
    private JdbcTemplate jdbc;

    @LocalServerPort
    private int port;

    @Test
    @Order(1)
    void aBidIsInTheNextAnswerOfTheThreeQueriesAndThenInTheCache() throws Exception {
        Auction auction = publish();
        String detail = "/api/auctions/" + auction.id();
        for (String path : new String[] {detail, "/api/auctions", detail + "/bids"}) {
            get(path);
            assertThat(source(get(path))).as(path).isEqualTo("cache");
        }

        bid(auction);

        for (String path : new String[] {detail, "/api/auctions", detail + "/bids"}) {
            HttpResponse<String> first = get(path);
            assertThat(source(first)).as(path).isEqualTo("primary");
            assertThat(first.body()).as(path).contains("120.5");
            HttpResponse<String> second = get(path);
            assertThat(source(second)).as(path).isEqualTo("cache");
            assertThat(second.body()).as(path).isEqualTo(first.body());
        }
    }

    @Test
    @Order(2)
    void aNewAuctionIsInTheListAtOnce() throws Exception {
        get("/api/auctions");
        assertThat(source(get("/api/auctions"))).isEqualTo("cache");

        Auction auction = publish();

        assertThat(get("/api/auctions").body()).contains(auction.id().toString());
    }

    /** Just after a new auction the list is not in the cache, so the answer of the search could take its place. */
    @Test
    @Order(3)
    void theSearchOfTheWordNullDoesNotEmptyTheCatalogue() throws Exception {
        Auction auction = publish();

        HttpResponse<String> search = get("/api/auctions?q=null");

        assertThat(search.body()).doesNotContain(auction.id().toString());
        assertThat(source(search)).isEqualTo("primary");
        assertThat(get("/api/auctions").body()).contains(auction.id().toString());
        assertThat(source(get("/api/auctions?q=camera"))).isEqualTo("primary");
        assertThat(source(get("/api/auctions"))).isEqualTo("cache");
    }

    @Test
    @Order(4)
    void theCloseAndThePaymentAreInTheNextAnswer() throws Exception {
        Auction auction = publish();
        bid(auction);
        String detail = "/api/auctions/" + auction.id();
        assertThat(get(detail).body()).contains("\"OPEN\"");

        jdbc.update("update auctions set closes_at = now() - interval '1 second' where id = ?", auction.id());
        closing.closeDueAuctions();
        assertThat(get(detail).body()).contains("\"CLOSED\"").doesNotContain("SUCCEEDED");

        jdbc.update("""
                insert into payment_attempts (id, bid_id, attempt_number, status, amount, currency)
                select ?, winner_bid_id, 9, 'SUCCEEDED', 120.50, 'usd' from auctions where id = ?
                """, UUID.randomUUID(), auction.id());
        payments.paymentChanged(auction.id());
        assertThat(get(detail).body()).contains("SUCCEEDED");
    }

    /** Last, because it stops Valkey. */
    @Test
    @Order(5)
    void withValkeyStoppedEverythingWorksOnThePrimary() throws Exception {
        VALKEY.stop();

        Auction auction = publish();
        bid(auction);

        HttpResponse<String> read = get("/api/auctions/" + auction.id());
        assertThat(source(read)).isEqualTo("primary");
        assertThat(read.body()).contains("\"bidCount\":1");
        assertThat(get("/actuator/health").statusCode()).isEqualTo(200);
    }

    private Auction publish() {
        return publishing.publish(createUser("Ana Seller"), new NewAuction("Vintage camera", "Good condition",
                Category.CAMERAS, new BigDecimal("120"), Instant.now().plus(2, ChronoUnit.HOURS), null), null).auction();
    }

    private void bid(Auction auction) {
        bidding.place(auction.id(), createUser("Luis Buyer"), new NewBid(new BigDecimal("120.50"), "key-1"));
    }

    private UUID createUser(String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into users (id, email, password_hash, display_name, city)
                values (?, ?, 'not-a-real-hash', ?, 'Quito')
                """, id, id + "@test.local", name);
        return id;
    }

    private HttpResponse<String> get(String path) throws Exception {
        return HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static String source(HttpResponse<String> response) {
        return response.headers().firstValue("X-Read-Source").orElse(null);
    }
}
