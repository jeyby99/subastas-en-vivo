package com.liveauctions.api.auction.adapter.in.graphql;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.auction.application.port.in.CloseAuctionUseCase;
import com.liveauctions.api.auction.application.port.in.PlaceBidUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionOutcome;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.BidStatus;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.auction.domain.NewBid;
import com.liveauctions.api.payment.domain.PaymentStatus;
import graphql.schema.GraphQLEnumType;
import graphql.schema.GraphQLObjectType;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.graphql.autoconfigure.GraphQlSourceBuilderCustomizer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.graphql.execution.GraphQlSource;
import org.springframework.graphql.execution.SchemaReport;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import tools.jackson.databind.json.JsonMapper;

/** GPW-156: the catalog as a client app reads it, over HTTP and against PostgreSQL in Docker. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "app.closing.enabled=false")
@Import({TestcontainersConfiguration.class, CatalogGraphQlTest.Observers.class})
class CatalogGraphQlTest {

    /** The fields with the same name in REST and in GraphQL. */
    private static final String SAME_FIELDS = "id title description category imageUrl startingPrice currentPrice"
            + " minimumRaise bidCount status outcome closesAt createdAt version leaderId winnerBidId finalPrice"
            + " paymentStatus winner { id displayName }";
    private static final String BID_FIELDS = "id bidderId bidderName amount status createdAt";

    @LocalServerPort
    private int port;
    @Autowired
    private AuctionRepository auctions;
    @Autowired
    private PlaceBidUseCase bidding;
    @Autowired
    private CloseAuctionUseCase closing;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private GraphQlSource schema;
    @Autowired
    private Observers observers;

    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper json = new JsonMapper();
    private UUID seller;
    private UUID luis;
    private UUID sara;
    private String tag;

    @BeforeEach
    void createUsers() {
        seller = createUser("Ana Seller");
        luis = createUser("Luis Buyer");
        sara = createUser("Sara Buyer");
        tag = "t" + seller.toString().substring(0, 8);
    }

    private UUID createUser(String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into users (id, email, password_hash, display_name, city)
                values (?, ?, 'not-a-real-hash', ?, 'Quito')
                """, id, id + "@test.local", name);
        return id;
    }

    private Auction publish(Category category, int closesInHours) {
        return auctions.create(seller, new NewAuction("Item " + tag, "Good condition", category,
                new BigDecimal("120.50"), Instant.now().plus(closesInHours, ChronoUnit.HOURS), null));
    }

    private UUID bid(Auction auction, UUID bidder, String amount) {
        return bidding.place(auction.id(), bidder, new NewBid(new BigDecimal(amount), "key-" + amount)).bid().id();
    }

    private HttpResponse<String> send(String body) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/graphql"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json").header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private String ask(String query, Map<String, Object> variables) throws Exception {
        HttpResponse<String> response = send(json.writeValueAsString(Map.of("query", query, "variables", variables)));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return response.body();
    }

    private <T> T data(String query, String path) throws Exception {
        String answer = ask(query, Map.of());
        assertThat(answer).doesNotContain("\"errors\"");
        return JsonPath.read(answer, "$.data." + path);
    }

    private String error(String query) throws Exception {
        return json.writeValueAsString(JsonPath.<Object>read(ask(query, Map.of()), "$.errors[0].extensions"));
    }

    private <T> T rest(String path) throws Exception {
        return JsonPath.read(http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
                HttpResponse.BodyHandlers.ofString()).body(), "$");
    }

    /** Criterion 2. A closed and paid auction, because it has a value in each field. */
    @Test
    void anAuctionAndItsBidsAreTheSameAsInRest() throws Exception {
        Auction auction = auctions.create(seller, new NewAuction("Cámara <1950> & \"lens\"", "Good\ncondition",
                Category.CAMERAS, new BigDecimal("120.50"), Instant.now().plus(2, ChronoUnit.HOURS),
                "https://example.test/photo.jpg"));
        bid(auction, sara, "125.55");
        UUID winner = bid(auction, luis, "999999.99");
        jdbc.update("update auctions set closes_at = now() - interval '1 second' where id = ?", auction.id());
        closing.closeDueAuctions();
        jdbc.update("""
                insert into payment_attempts (id, bid_id, attempt_number, status, amount, currency)
                values (?, ?, 9, 'SUCCEEDED', 999999.99, 'usd')
                """, UUID.randomUUID(), winner);

        Map<String, Object> graphQl = data("{ auction(id: \"%s\") { %s seller { id name city } bids { %s } } }"
                .formatted(auction.id(), SAME_FIELDS, BID_FIELDS), "auction");

        Map<String, Object> expected = new LinkedHashMap<>(rest("/api/auctions/" + auction.id()));
        assertThat(expected.remove("watchers")).isEqualTo(0);
        expected.put("seller", Map.of("id", expected.remove("sellerId"), "name", expected.remove("sellerName"),
                "city", expected.remove("sellerCity")));
        List<Map<String, Object>> bids = rest("/api/auctions/" + auction.id() + "/bids");
        bids.forEach(bid -> bid.keySet().removeAll(List.of("auctionId", "idempotencyKey")));
        expected.put("bids", bids);
        assertThat(graphQl).usingRecursiveComparison().isEqualTo(expected);
        assertThat(expected).doesNotContainValue(null).hasSize(21);
        assertThat(bids).hasSize(2);
    }

    /** The header of GPW-227, which says which storage answered. It is lost if the queries run in another thread. */
    @Test
    void theAnswerSaysWhichDatabaseWasRead() throws Exception {
        assertThat(send("{\"query\": \"{ auctions { id bids { id } } }\"}").headers().firstValue("X-Read-Source"))
                .hasValue("primary");
    }

    /** Criterion 1. */
    @Test
    void theListHasOnlyTheFieldsOfTheQueryAndTheFiltersOfRest() throws Exception {
        Auction guitar = publish(Category.MUSIC, 3);
        Auction camera = publish(Category.CAMERAS, 1);

        assertThat(this.<Object>data("{ auctions(q: \"%s\") { id bidCount } }".formatted(tag), "auctions"))
                .isEqualTo(List.of(Map.of("id", camera.id().toString(), "bidCount", 0),
                        Map.of("id", guitar.id().toString(), "bidCount", 0)));
        assertThat(this.<List<String>>data("{ auctions(status: OPEN, category: MUSIC, q: \"%s\") { id } }"
                .formatted(tag), "auctions[*].id")).containsExactly(guitar.id().toString());
        assertThat(this.<List<String>>data("{ auctions(status: CLOSED, q: \"%s\") { id } }".formatted(tag),
                "auctions[*].id")).isEmpty();
    }

    /** Criterion 4. The two "bids" have other arguments, and each one gets its own answer. */
    @Test
    void theNewestBidsOfEachAuctionAndTheOnesOfOnePerson() throws Exception {
        Auction camera = publish(Category.CAMERAS, 1);
        Auction guitar = publish(Category.MUSIC, 2);
        publish(Category.HOME, 3);
        for (Auction auction : List.of(camera, guitar)) {
            bid(auction, luis, "130");
            bid(auction, sara, "140");
            bid(auction, sara, "150");
        }

        String query = "query($me: ID!) { auctions(q: \"%s\") { newest: bids(first: 2) { amount } bids(bidderId: $me)"
                + " { bidderId amount } } }";
        String answer = ask(query.formatted(tag), Map.of("me", luis));

        assertThat(JsonPath.<Object>read(answer, "$.data.auctions[*].newest[*].amount"))
                .isEqualTo(List.of(150.0, 140.0, 150.0, 140.0));
        assertThat(JsonPath.<Object>read(answer, "$.data.auctions[*].bids[*].amount"))
                .isEqualTo(List.of(130.0, 130.0));
        assertThat(JsonPath.<List<Object>>read(answer, "$.data.auctions[2].bids")).isEmpty();
    }

    @Test
    void withoutANumberTheAnswerHasTwentyBids() throws Exception {
        Auction auction = publish(Category.CAMERAS, 1);
        for (int i = 0; i < 21; i++) {
            bid(auction, luis, String.valueOf(200 + 10 * i));
        }

        assertThat(this.<List<Double>>data("{ auction(id: \"%s\") { bids { amount } } }".formatted(auction.id()),
                "auction.bids[*].amount")).hasSize(20).startsWith(400.0).endsWith(210.0);
    }

    /** Criterion 3. */
    @Test
    void theNumberOfSqlStatementsDoesNotGrowWithTheCatalog() throws Exception {
        String query = "{ auctions(q: \"%s\") { %s bids { %s } } }".formatted(tag, SAME_FIELDS, BID_FIELDS);
        IntStream.range(0, 2).forEach(i -> bid(publish(Category.CAMERAS, 1), luis, "130"));
        int withTwo = statementsOf(query, 2);
        IntStream.range(0, 18).forEach(i -> bid(publish(Category.CAMERAS, 1), luis, "130"));

        assertThat(statementsOf(query, 20)).isEqualTo(withTwo).isEqualTo(2);
    }

    private int statementsOf(String query, int auctions) throws Exception {
        observers.statements.set(0);
        assertThat(this.<List<Object>>data(query, "auctions[*].bids[*].id")).hasSize(auctions);
        return observers.statements.get();
    }

    /** Criterion 5. */
    @ParameterizedTest
    @ValueSource(strings = {"00000000-0000-0000-0000-000000000000", "not-a-uuid", ""})
    void anAuctionThatDoesNotExistIsNullWithNotFound(String id) throws Exception {
        String answer = ask("query($id: ID!) { auction(id: $id) { id } }", Map.of("id", id));

        assertThat(JsonPath.<Object>read(answer, "$.data")).isEqualTo(Collections.singletonMap("auction", null));
        assertThat(JsonPath.<Object>read(answer, "$.errors[0].message")).isEqualTo("The auction does not exist.");
        assertThat(JsonPath.<Object>read(answer, "$.errors[0].extensions"))
                .isEqualTo(Map.of("code", "NOT_FOUND", "params", Map.of(), "classification", "NOT_FOUND"));
        assertThat(JsonPath.<List<Object>>read(answer, "$.errors")).hasSize(1);
    }

    /** Criterion 6. */
    @Test
    void aWrongValueIsAValidationErrorWithTheNameOfItsField() throws Exception {
        Auction auction = publish(Category.CAMERAS, 1);
        String bids = "{ auction(id: \"" + auction.id() + "\") { bids(%s) { id } } }";

        for (String first : List.of("-1", "0", "101")) {
            assertThat(error(bids.formatted("first: " + first))).contains("\"VALIDATION_ERROR\"", "\"field\":\"first\"");
        }
        assertThat(error(bids.formatted("bidderId: \"luis\"")))
                .contains("\"VALIDATION_ERROR\"", "\"field\":\"bidderId\"");
        assertThat(error("{ auctions(q: \"%s\") { id } }".formatted("x".repeat(101))))
                .contains("\"VALIDATION_ERROR\"", "\"field\":\"q\"");
    }

    /** PostgreSQL fails with a null character. It answered 500 in REST too, and the alarm counted it. */
    @Test
    void aSearchWithANullCharacterIsAMistakeOfTheClient() throws Exception {
        assertThat(error("{ auctions(q: \"a\\u0000b\") { id } }"))
                .contains("\"VALIDATION_ERROR\"", "\"field\":\"q\"");
        assertThat(this.<Map<String, Object>>rest("/api/auctions?q=a%00b")).containsEntry("code", "VALIDATION_ERROR");
    }

    /** Criterion 7. */
    @ParameterizedTest
    @ValueSource(strings = {
        "mutation { placeBid(auctionId: \"1\", amount: 1) { id } }",
        "subscription { auctions { id } }",
        "{ auctions { bids { idempotencyKey } } }",
        "{ auctions { seller { email } } }",
        "{ auctions(status: FINISHED) { id } }",
        "{ auctions { bids(first: null) { id } } }",
        "{ auctions { id }"
    })
    void whatIsNotInTheSchemaNeverReachesTheDatabase(String query) throws Exception {
        observers.statements.set(0);

        assertThat(ask(query, Map.of())).contains("\"errors\"").doesNotContain("\"data\":{");
        assertThat(observers.statements).hasValue(0);
    }

    /** The schema is written by hand, so this is what keeps it equal to the code. */
    @Test
    void theSchemaAndTheCodeAgree() {
        SchemaReport report = observers.report;
        assertThat(report.unmappedFields()).isEmpty();
        assertThat(report.unmappedRegistrations()).isEmpty();
        assertThat(report.unmappedArguments()).isEmpty();
        assertThat(report.skippedTypes()).isEmpty();
        assertThat(schema.schema().isSupportingMutations()).isFalse();

        Stream.of(AuctionStatus.values(),
                AuctionOutcome.values(),
                BidStatus.values(), Category.values(),
                PaymentStatus.values()).forEach(values -> {
                    String name = values[0].getDeclaringClass().getSimpleName();
                    GraphQLEnumType type = (GraphQLEnumType) schema.schema().getType(name);
                    assertThat(type.getValues()).as(name).extracting("name")
                            .containsExactly(Stream.of(values).map(Enum::name).toArray());
                });
        assertThat(((GraphQLObjectType) schema.schema().getType("Bid")).getFieldDefinitions()).extracting("name")
                .doesNotContain("idempotencyKey");
    }

    /** Counts the SQL statements of the API and keeps what Spring says about the schema. */
    @TestConfiguration
    static class Observers {

        private final AtomicInteger statements = new AtomicInteger();
        private SchemaReport report;

        @Bean
        GraphQlSourceBuilderCustomizer keepTheReport() {
            return builder -> builder.inspectSchemaMappings(found -> report = found);
        }

        @Bean
        static BeanPostProcessor countStatements(ObjectProvider<Observers> observers) {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String name) {
                    return bean instanceof DataSource database ? new DelegatingDataSource(database) {
                        @Override
                        public Connection getConnection() throws SQLException {
                            return counting(super.getConnection(), observers.getObject().statements);
                        }
                    } : bean;
                }
            };
        }

        private static Connection counting(Connection real, AtomicInteger statements) {
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                    new Class<?>[] {Connection.class}, (proxy, method, arguments) -> {
                        if (method.getName().equals("prepareStatement")) {
                            statements.incrementAndGet();
                        }
                        try {
                            return method.invoke(real, arguments);
                        } catch (InvocationTargetException e) {
                            throw e.getCause();
                        }
                    });
        }
    }
}
