package com.liveauctions.api.auction.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.auction.application.port.in.PlaceBidUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.auction.domain.NewBid;
import com.liveauctions.api.shared.web.ReadSources;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * GPW-227, criteria 2, 3, 5 and 7: the API with two databases. The second one has the same schema, but this
 * test copies the rows by hand, so it decides how far behind the replica is.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "app.closing.enabled=false")
@Import(TestcontainersConfiguration.class)
@Testcontainers
@DirtiesContext
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ReadReplicaTest {

    @Container
    private static final PostgreSQLContainer REPLICA = new PostgreSQLContainer("postgres:17-alpine");

    @DynamicPropertySource
    static void readFromTheReplica(DynamicPropertyRegistry registry) {
        registry.add("app.read-datasource.url", REPLICA::getJdbcUrl);
        // The primary gets its address, user and password from @ServiceConnection.
        registry.add("spring.datasource.username", REPLICA::getUsername);
        registry.add("spring.datasource.password", REPLICA::getPassword);
    }

    @Autowired
    private AuctionRepository commands;

    @Autowired
    private PlaceBidUseCase bidding;

    @Autowired
    private JdbcTemplate primary;

    @Autowired
    private AuctionQueryAdapter primaryQueries;

    @Autowired
    private ReadSources sources;

    @Value("${local.server.port}")
    private int port;

    @Test
    @Order(1)
    void theQueriesReadTheReplicaAndTheCommandsThePrimary() throws Exception {
        Auction auction = publish();
        copyToTheReplica(auction);

        bidding.place(auction.id(), createUser(primary, "Luis Buyer"), new NewBid(new BigDecimal("120"), "key-1"));

        // The replica of this test never gets the bid.
        HttpResponse<String> read = get("/api/auctions/" + auction.id());
        assertThat(source(read)).isEqualTo("replica");
        assertThat(read.body()).contains("\"bidCount\":0").contains("\"version\":1");
        assertThat(source(get("/api/auctions"))).isEqualTo("replica");
        assertThat(source(get("/api/auctions/" + auction.id() + "/bids"))).isEqualTo("replica");
        // A read inside a command sees the bid at once: the status event of a payment uses it (decision 4).
        assertThat(commands.findById(auction.id()).orElseThrow().bidCount()).isEqualTo(1);
    }

    @Test
    @Order(2)
    void anAuctionThatIsNotOnTheReplicaYetComesFromThePrimary() throws Exception {
        Auction auction = publish();

        HttpResponse<String> read = get("/api/auctions/" + auction.id());

        assertThat(read.statusCode()).isEqualTo(200);
        assertThat(source(read)).isEqualTo("primary");
        assertThat(get("/api/auctions/" + UUID.randomUUID()).statusCode()).isEqualTo(404);
    }

    /**
     * A paused container keeps its connections open and never answers; a stopped one closes them. The test has
     * its own connections, because after a failure the ones of the API do not try the replica for 30 seconds.
     */
    @Test
    @Order(3)
    void aFrozenReplicaDoesNotBlockTheQueries() {
        Auction auction = publish();
        copyToTheReplica(auction);
        bidding.place(auction.id(), createUser(primary, "Luis Buyer"), new NewBid(new BigDecimal("120"), "key-1"));
        var docker = DockerClientFactory.instance().client();
        var queries = new ReplicaFirstAuctionQueries(primaryQueries, sources, Clock.systemUTC(),
                REPLICA.getJdbcUrl(), REPLICA.getUsername(), REPLICA.getPassword());
        try {
            // The replica of this test never gets the bid, so the count tells which database answered.
            assertThat(bidCount(queries, auction)).isZero();
            // At once: HikariCP checks a connection again only 500 ms after its last use, and that check has a limit.
            docker.pauseContainerCmd(REPLICA.getContainerId()).exec();
            try {
                int bids = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> bidCount(queries, auction));
                assertThat(bids).isEqualTo(1);
            } finally {
                docker.unpauseContainerCmd(REPLICA.getContainerId()).exec();
            }
        } finally {
            queries.close();
        }
    }

    /** Last, because it stops the replica. */
    @Test
    @Order(4)
    void withTheReplicaStoppedEverythingWorksOnThePrimary() throws Exception {
        REPLICA.stop();
        Auction auction = publish();
        bidding.place(auction.id(), createUser(primary, "Luis Buyer"), new NewBid(new BigDecimal("120"), "key-1"));

        Instant before = Instant.now();
        HttpResponse<String> first = get("/api/auctions/" + auction.id());
        assertThat(Duration.between(before, Instant.now())).isLessThan(Duration.ofSeconds(4));
        assertThat(source(first)).isEqualTo("primary");
        assertThat(first.body()).contains("\"bidCount\":1");

        before = Instant.now();
        for (int i = 0; i < 5; i++) {
            assertThat(source(get("/api/auctions"))).isEqualTo("primary");
        }
        assertThat(Duration.between(before, Instant.now())).as("it does not wait for the replica each time")
                .isLessThan(Duration.ofSeconds(2));
        assertThat(get("/actuator/health").statusCode()).isEqualTo(200);
    }

    private static int bidCount(ReplicaFirstAuctionQueries queries, Auction auction) {
        return queries.findById(auction.id()).orElseThrow().bidCount();
    }

    private Auction publish() {
        return commands.create(createUser(primary, "Ana Seller"), new NewAuction("Vintage camera", "Good condition",
                Category.CAMERAS, new BigDecimal("120"), Instant.now().plus(2, ChronoUnit.HOURS), null));
    }

    private static void copyToTheReplica(Auction auction) {
        var replica = new DriverManagerDataSource(REPLICA.getJdbcUrl(), REPLICA.getUsername(), REPLICA.getPassword());
        Flyway.configure().dataSource(replica).load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(replica);
        UUID seller = createUser(jdbc, "Ana Seller");
        UUID item = UUID.randomUUID();
        jdbc.update("""
                insert into items (id, seller_id, title, category, starting_price)
                values (?, ?, 'Vintage camera', 'CAMERAS', 120)
                """, item, seller);
        jdbc.update("""
                insert into auctions (id, item_id, status, current_price, minimum_raise, closes_at)
                values (?, ?, 'OPEN', 120, 5, now() + interval '2 hours')
                """, auction.id(), item);
    }

    private static UUID createUser(JdbcTemplate jdbc, String name) {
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
