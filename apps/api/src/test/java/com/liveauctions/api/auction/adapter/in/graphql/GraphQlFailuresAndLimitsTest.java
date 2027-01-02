package com.liveauctions.api.auction.adapter.in.graphql;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.jayway.jsonpath.JsonPath;
import com.liveauctions.api.auction.application.port.in.GetAuctionUseCase;
import com.liveauctions.api.auction.application.port.in.LatestBidsUseCase;
import com.liveauctions.api.auction.application.port.in.ListAuctionsUseCase;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.Seller;
import com.liveauctions.api.shared.monitoring.HiddenFailures;
import graphql.introspection.IntrospectionQuery;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.json.JsonMapper;

/** GPW-156, criteria 8 and 9: a real server with use cases that fail or count, and no database. */
@SpringBootTest(classes = GraphQlFailuresAndLimitsTest.ServerOnly.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "management.endpoint.health.group.lb.include=ping")
class GraphQlFailuresAndLimitsTest {

    private static final String AUCTION = "id title description category imageUrl startingPrice currentPrice"
            + " minimumRaise bidCount status outcome closesAt createdAt version leaderId winnerBidId finalPrice"
            + " paymentStatus seller { id name city } winner { id displayName }";
    private static final String BID = "{ id bidderId bidderName amount status createdAt }";
    private static final String EVERYTHING = "auctions(status: OPEN, category: HOME, q: \"a\") { " + AUCTION
            + " bids(bidderId: \"" + UUID.randomUUID() + "\", first: 20) " + BID + " }";

    @LocalServerPort
    private int port;
    @Autowired
    private MeterRegistry registry;
    @Autowired
    private ServerOnly catalog;

    private final HttpClient http = HttpClient.newHttpClient();
    private final ListAppender<ILoggingEvent> log = new ListAppender<>();

    @BeforeEach
    void startFromZero() {
        registry.clear();
        catalog.queries = 0;
        catalog.failure = null;
        catalog.version = 1;
        log.start();
        root().addAppender(log);
    }

    @AfterEach
    void stopListening() {
        root().detachAppender(log);
    }

    private static Logger root() {
        return (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    }

    private List<ILoggingEvent> errorsInTheLog() {
        return log.list.stream().filter(line -> line.getLevel() == Level.ERROR).toList();
    }

    private double hiddenFailures() {
        return registry.find("api.hidden.failures").counters().stream().mapToDouble(Counter::count).sum();
    }

    private HttpResponse<String> send(String query, String accept) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/graphql"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json").header("Accept", accept)
                .POST(HttpRequest.BodyPublishers.ofString(new JsonMapper().writeValueAsString(Map.of("query", query))))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private String ask(String query) throws Exception {
        HttpResponse<String> response = send(query, "application/json");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return response.body();
    }

    /** Criterion 8. The query of the bids fails once, but each of the three auctions gets its exception. */
    @ParameterizedTest
    @ValueSource(strings = {"{ auctions { id bids { id } } }", "{ auction(id: \"%s\") { id } }"})
    void anUnexpectedErrorHasNoDetailsAndCountsOnce(String query) throws Exception {
        catalog.failure = new IllegalStateException("password=secret of the database");

        HttpResponse<String> response = send(query.formatted(UUID.randomUUID()), "application/json");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<Object>read(response.body(), "$.errors[0].extensions"))
                .isEqualTo(Map.of("code", "INTERNAL_ERROR", "params", Map.of(), "classification", "INTERNAL_ERROR"));
        assertThat(response.body()).contains("Something went wrong. Please try again.").doesNotContain("secret");
        assertThat(hiddenFailures()).isEqualTo(1);
        assertThat(errorsInTheLog()).singleElement()
                .satisfies(line -> assertThat(line.getThrowableProxy().getMessage()).contains("password=secret"));
    }

    /** A value that the schema does not allow is a failure of the API, not of the client. */
    @Test
    void aValueThatDoesNotFitInTheSchemaAlsoCounts() throws Exception {
        catalog.version = Integer.MAX_VALUE + 1L;

        assertThat(ask("{ auctions { version } }")).contains("\"errors\"");

        assertThat(hiddenFailures()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{ auctions { price } }", "{ auctions", "mutation { a }", "{ auction(id: \"x\") { id } }",
        "{ auctions { bids(first: 0) { id } } }", "{ a: auctions { id } b: auctions { id } }"})
    void theMistakesOfAClientAreNotFailures(String query) throws Exception {
        assertThat(ask(query)).contains("\"errors\"");

        assertThat(hiddenFailures()).isZero();
        assertThat(errorsInTheLog()).isEmpty();
    }

    /** Criterion 9: what a screen or a tool needs. */
    @ParameterizedTest
    @MethodSource
    void usefulQueriesFitInTheLimits(String query) throws Exception {
        assertThat(ask(query)).doesNotContain("\"errors\"");
    }

    static Stream<String> usefulQueriesFitInTheLimits() {
        return Stream.of("{ " + EVERYTHING + " }", "query($me: ID! = \"" + UUID.randomUUID()
                + "\") { auctions { id bids(bidderId: $me, first: 1) { id } } }",
                "{ auction(id: \"" + UUID.randomUUID() + "\") { " + AUCTION + " bids(first: 100) " + BID + " } }",
                "{ auctions { bids(first: 54) " + BID + " } }",
                "{ auctions { a: title b: description } }", IntrospectionQuery.INTROSPECTION_QUERY);
    }

    /** Criterion 9: nothing is read for a query that is too large. */
    @ParameterizedTest
    @MethodSource
    void aQueryThatIsTooLargeRunsNothing(String query) throws Exception {
        assertThat(ask(query)).contains("\"errors\"").hasSizeLessThan(1_000);
        assertThat(send(query, "application/graphql-response+json").statusCode()).isEqualTo(400);

        assertThat(catalog.queries).isZero();
    }

    static Stream<String> aQueryThatIsTooLargeRunsNothing() {
        return Stream.of(
                "{ a: auctions { id } b: auctions { id } }",
                "{ " + EVERYTHING + " again: auctions { id } }",
                "{ auctions { " + repeated("description", 60) + " } }",
                "{ auctions { ...A ...B } } fragment A on Auction { a: description b: description }"
                        + " fragment B on Auction { c: description }",
                "{ auctions { " + repeated("bids(first: 10) { id }", 3) + " } }",
                "{ auctions { bids(first: 55) " + BID + " } }",
                "query($first: Int! = 100) { auctions { ...A } } fragment A on Auction { bids(first: $first) { id } }",
                "{ auctions { bids(first: " + Integer.MAX_VALUE + ") { id } " + repeated("description", 60) + " } }",
                "{ auctions { " + repeated("__typename", 1_000) + " } }",
                "{ auctions { id } } #" + "x".repeat(10_000));
    }

    private static String repeated(String field, int times) {
        return IntStream.range(0, times).mapToObj(i -> "a" + i + ": " + field).collect(Collectors.joining(" "));
    }

    /** The adapter of GraphQL with three auctions. A failure breaks every query except the one of the list. */
    @Configuration
    @EnableAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
    @Import({CatalogGraphQlController.class, GraphQlErrors.class, GraphQlLimits.class, GraphQlRequests.class,
        HiddenFailures.class})
    static class ServerOnly {

        private int queries;
        private RuntimeException failure;
        private long version = 1;

        @Bean
        ListAuctionsUseCase list() {
            return filter -> {
                queries++;
                return Stream.generate(this::auction).limit(3).toList();
            };
        }

        @Bean
        GetAuctionUseCase get() {
            return id -> {
                answer();
                return auction();
            };
        }

        @Bean
        LatestBidsUseCase latestBids() {
            return (auctions, filter) -> {
                answer();
                return auctions.stream().collect(Collectors.toMap(id -> id, id -> List.<Bid>of()));
            };
        }

        private void answer() {
            queries++;
            if (failure != null) {
                throw failure;
            }
        }

        private Auction auction() {
            Instant now = Instant.parse("2026-12-31T15:00:00Z");
            return new Auction(UUID.randomUUID(), new Seller(UUID.randomUUID(), "Ana", "Quito"), "Camera", "Good",
                    Category.CAMERAS, null, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ONE, 0, null, null,
                    AuctionStatus.OPEN, now, version, now);
        }

        @Bean
        SecurityFilterChain open(HttpSecurity http) throws Exception {
            return http.csrf(csrf -> csrf.disable()).authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                    .build();
        }
    }
}
