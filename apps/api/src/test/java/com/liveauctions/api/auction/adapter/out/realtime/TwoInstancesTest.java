package com.liveauctions.api.auction.adapter.out.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.ApiApplication;
import com.liveauctions.api.auction.application.port.in.PlaceBidUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.auction.domain.NewBid;
import com.liveauctions.api.shared.ratelimit.RequestCounter;
import com.liveauctions.api.shared.realtime.LiveMessages;
import com.liveauctions.api.user.application.port.out.LoginAttempts;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Criterion 1 of GPW-199: two complete copies of the API, with one PostgreSQL and one Valkey, as behind
 * the load balancer. A buyer sees a bid whichever instance accepted it.
 */
@Testcontainers
class TwoInstancesTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @Container
    private static final GenericContainer<?> VALKEY =
            new GenericContainer<>("valkey/valkey:8-alpine").withExposedPorts(6379);

    private static ConfigurableApplicationContext first;
    private static ConfigurableApplicationContext second;

    private final List<WebSocketStompClient> clients = new ArrayList<>();

    /** The second one starts while Valkey does not answer: it must start anyway and join later. */
    @BeforeAll
    static void startBoth() throws Exception {
        first = startInstance();
        VALKEY.getDockerClient().pauseContainerCmd(VALKEY.getContainerId()).exec();
        try {
            second = startInstance();
        } finally {
            VALKEY.getDockerClient().unpauseContainerCmd(VALKEY.getContainerId()).exec();
        }
    }

    @AfterAll
    static void stopBoth() {
        second.close();
        first.close();
    }

    @AfterEach
    void disconnect() {
        clients.forEach(WebSocketStompClient::stop);
    }

    @Test
    void aBuyerSeesOnceTheBidThatTheOtherInstanceAccepted() throws Exception {
        waitUntilTheyShareEvents();
        Auction auction = publish();
        UUID luis = createUser("Luis Buyer");
        String topic = "/topic/auctions/" + auction.id();
        BlockingQueue<Map<String, Object>> sameInstance = subscribe(first, topic + "/price");
        BlockingQueue<Map<String, Object>> otherInstance = subscribe(second, topic + "/price");
        BlockingQueue<Map<String, Object>> otherBids = subscribe(second, topic + "/bids");
        Thread.sleep(500); // SUBSCRIBE is asynchronous

        first.getBean(PlaceBidUseCase.class).place(auction.id(), luis, new NewBid(new BigDecimal("120"), "key-1"));

        Map<String, Object> price = otherInstance.poll(2, TimeUnit.SECONDS);
        assertThat(price).isNotNull().containsEntry("type", "price").containsEntry("version", 2)
                .containsEntry("leaderId", luis.toString());
        assertThat(sameInstance.poll(2, TimeUnit.SECONDS)).as("the same event").isEqualTo(price);
        assertThat(otherBids.poll(2, TimeUnit.SECONDS)).isNotNull().containsEntry("type", "bid");
        assertThat(sameInstance.poll(1, TimeUnit.SECONDS)).as("a second copy").isNull();
        assertThat(otherInstance.poll(100, TimeUnit.MILLISECONDS)).as("a second copy").isNull();
    }

    @Test
    void theInstancesShareEventsAgainAfterValkeyCutsTheirConnections() throws Exception {
        waitUntilTheyShareEvents();
        Auction auction = publish();
        UUID luis = createUser("Luis Buyer");
        BlockingQueue<Map<String, Object>> otherInstance =
                subscribe(second, "/topic/auctions/" + auction.id() + "/price");

        VALKEY.execInContainer("valkey-cli", "client", "kill", "type", "pubsub");
        VALKEY.execInContainer("valkey-cli", "client", "kill", "type", "normal");
        waitUntilTheyShareEvents();

        first.getBean(PlaceBidUseCase.class).place(auction.id(), luis, new NewBid(new BigDecimal("120"), "key-1"));

        assertThat(otherInstance.poll(5, TimeUnit.SECONDS)).isNotNull().containsEntry("version", 2);
        assertThat(otherInstance.poll(1, TimeUnit.SECONDS)).as("a second copy").isNull();
    }

    /** GPW-226, criterion 5: 6 writes to each instance, and the 11th and 12th are over the limit of 10. */
    @Test
    void theInstancesCountTheRequestsOfAHostTogether() {
        long minute = Instant.now().getEpochSecond() / 60;
        String host = "writes:" + UUID.randomUUID();
        List<Integer> counts = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            counts.add(first.getBean(RequestCounter.class).increment(host, minute));
            counts.add(second.getBean(RequestCounter.class).increment(host, minute));
        }

        assertThat(counts).containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12);
    }

    /** GPW-199, point 4: changing of instance gives nobody more attempts. */
    @Test
    void theInstancesCountTheFailedSignInsTogether() throws Exception {
        LoginAttempts one = first.getBean(LoginAttempts.class);
        LoginAttempts other = second.getBean(LoginAttempts.class);
        for (int i = 0; i < 3; i++) {
            one.recordFailure("ana@test.local");
        }
        other.recordFailure("ana@test.local");
        assertThat(other.isBlocked("ana@test.local")).isFalse();
        other.recordFailure("ana@test.local");

        assertThat(one.isBlocked("ana@test.local")).isTrue();
        assertThat(other.isBlocked("ana@test.local")).isTrue();
        other.reset("ana@test.local");
        assertThat(one.isBlocked("ana@test.local")).isFalse();

        // The limit of the client IP: 20 failures, each one with another e-mail.
        for (int i = 0; i < 10; i++) {
            assertThat(failedSignIn(first)).isEqualTo(401);
            assertThat(failedSignIn(second)).isEqualTo(401);
        }
        assertThat(failedSignIn(first)).isEqualTo(429);
        assertThat(failedSignIn(second)).isEqualTo(429);
    }

    private static int failedSignIn(ConfigurableApplicationContext instance) throws Exception {
        String port = instance.getEnvironment().getProperty("local.server.port");
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"email": "%s@test.local", "password": "not-the-password"}""".formatted(UUID.randomUUID())))
                .build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    /** Real events in both directions: the number of subscriptions in Valkey does not say whose they are. */
    private void waitUntilTheyShareEvents() throws Exception {
        waitUntilItArrives(first, second);
        waitUntilItArrives(second, first);
    }

    private void waitUntilItArrives(ConfigurableApplicationContext from, ConfigurableApplicationContext to)
            throws Exception {
        String topic = "/topic/test/" + UUID.randomUUID();
        BlockingQueue<Map<String, Object>> received = subscribe(to, topic);
        Map<String, Object> event = null;
        for (int tries = 0; tries < 20 && event == null; tries++) {
            from.getBean(LiveMessages.class).send(topic, Map.of("try", tries));
            event = received.poll(1, TimeUnit.SECONDS);
        }
        assertThat(event).as("an event of the other instance").isNotNull();
    }

    private static ConfigurableApplicationContext startInstance() {
        return new SpringApplicationBuilder(ApiApplication.class).web(WebApplicationType.SERVLET).run(
                "--server.port=0",
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword(),
                "--app.jwt.secret=dGVzdC1vbmx5LWp3dC1zZWNyZXQtZm9yLWxpdmUtYXVjdGlvbnMtYXBp",
                "--app.valkey.url=redis://" + VALKEY.getHost() + ":" + VALKEY.getMappedPort(6379));
    }

    private static UUID createUser(String name) {
        UUID id = UUID.randomUUID();
        first.getBean(JdbcTemplate.class).update("""
                insert into users (id, email, password_hash, display_name, city)
                values (?, ?, 'not-a-real-hash', ?, 'Quito')
                """, id, id + "@test.local", name);
        return id;
    }

    private static Auction publish() {
        return first.getBean(AuctionRepository.class).create(createUser("Ana Seller"),
                new NewAuction("Vintage camera", "Good condition", Category.CAMERAS, new BigDecimal("120"),
                        Instant.now().plus(2, ChronoUnit.HOURS), null));
    }

    /** One browser tab, connected to that instance. */
    private BlockingQueue<Map<String, Object>> subscribe(ConfigurableApplicationContext instance, String destination)
            throws Exception {
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new JacksonJsonMessageConverter());
        clients.add(client);
        String port = instance.getEnvironment().getProperty("local.server.port");
        StompSession session = client.connectAsync("ws://localhost:" + port + "/ws", new StompSessionHandlerAdapter() { })
                .get(5, TimeUnit.SECONDS);
        BlockingQueue<Map<String, Object>> received = new LinkedBlockingQueue<>();
        session.subscribe(destination, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return Map.class;
            }

            @Override
            @SuppressWarnings("unchecked")
            public void handleFrame(StompHeaders headers, Object payload) {
                received.add((Map<String, Object>) payload);
            }
        });
        return received;
    }
}
