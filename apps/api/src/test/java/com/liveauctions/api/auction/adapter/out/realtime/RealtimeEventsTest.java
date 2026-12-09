package com.liveauctions.api.auction.adapter.out.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.auction.application.port.in.BidPlacement;
import com.liveauctions.api.auction.application.port.in.PlaceBidUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.auction.domain.NewBid;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

/** Real server on a random port, real STOMP clients: what two open browser tabs would see. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class RealtimeEventsTest {

    @LocalServerPort
    private int port;

    @Autowired
    private PlaceBidUseCase bidding;

    @Autowired
    private AuctionRepository auctions;

    @Autowired
    private JdbcTemplate jdbc;

    private final List<WebSocketStompClient> clients = new ArrayList<>();

    @AfterEach
    void disconnect() {
        clients.forEach(WebSocketStompClient::stop);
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

    /** One client is one browser tab connected to /ws. */
    private StompSession connect() throws Exception {
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new JacksonJsonMessageConverter());
        clients.add(client);
        return client.connectAsync("ws://localhost:" + port + "/ws", new StompSessionHandlerAdapter() { })
                .get(5, TimeUnit.SECONDS);
    }

    private BlockingQueue<Map<String, Object>> subscribe(StompSession session, String destination) {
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

    /** SUBSCRIBE is asynchronous; give the broker a moment to register it before publishing. */
    private static void waitForSubscriptions() throws InterruptedException {
        Thread.sleep(500);
    }

    @Test
    void twoOpenTabsReceiveTheNewPriceAndTheBidAfterCommit() throws Exception {
        Auction auction = publish();
        UUID luis = createUser("Luis Buyer");
        String topic = "/topic/auctions/" + auction.id();
        BlockingQueue<Map<String, Object>> firstTab = subscribe(connect(), topic + "/price");
        BlockingQueue<Map<String, Object>> secondTab = subscribe(connect(), topic + "/price");
        BlockingQueue<Map<String, Object>> bidFeed = subscribe(connect(), topic + "/bids");
        waitForSubscriptions();

        bidding.place(auction.id(), luis, new NewBid(new BigDecimal("120"), "key-1"));

        for (BlockingQueue<Map<String, Object>> tab : List.of(firstTab, secondTab)) {
            Map<String, Object> price = tab.poll(5, TimeUnit.SECONDS);
            assertThat(price).isNotNull();
            assertThat(price).containsEntry("type", "price")
                    .containsEntry("bidCount", 1)
                    .containsEntry("version", 2)
                    .containsEntry("leaderId", luis.toString());
        }
        Map<String, Object> bid = bidFeed.poll(5, TimeUnit.SECONDS);
        assertThat(bid).isNotNull().containsEntry("type", "bid").containsEntry("version", 2);
        assertThat(bid.get("bid")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                .containsEntry("bidderName", "Luis Buyer");
    }

    @Test
    void aRetryPublishesNothingNew() throws Exception {
        Auction auction = publish();
        UUID luis = createUser("Luis Buyer");
        BlockingQueue<Map<String, Object>> tab =
                subscribe(connect(), "/topic/auctions/" + auction.id() + "/price");
        waitForSubscriptions();

        bidding.place(auction.id(), luis, new NewBid(new BigDecimal("120"), "key-1"));
        bidding.place(auction.id(), luis, new NewBid(new BigDecimal("120"), "key-1"));

        assertThat(tab.poll(5, TimeUnit.SECONDS)).isNotNull();
        assertThat(tab.poll(1, TimeUnit.SECONDS)).isNull();
    }

    @Test
    void theSchedulerClosesADueAuctionWithinTwoSecondsAndEveryTabHearsIt() throws Exception {
        Auction auction = publish();
        UUID luis = createUser("Luis Buyer");
        BidPlacement winning = bidding.place(auction.id(), luis, new NewBid(new BigDecimal("120"), "key-1"));
        String topic = "/topic/auctions/" + auction.id() + "/status";
        BlockingQueue<Map<String, Object>> firstTab = subscribe(connect(), topic);
        BlockingQueue<Map<String, Object>> secondTab = subscribe(connect(), topic);
        waitForSubscriptions();

        // No request closes it: only the server clock and the closing scheduler (GPW-130).
        jdbc.update("update auctions set closes_at = now() where id = ?", auction.id());

        for (BlockingQueue<Map<String, Object>> tab : List.of(firstTab, secondTab)) {
            Map<String, Object> status = tab.poll(3, TimeUnit.SECONDS);
            assertThat(status).isNotNull();
            assertThat(status).containsEntry("type", "status")
                    .containsEntry("status", "CLOSED")
                    .containsEntry("outcome", "PENDING")
                    .containsEntry("winnerBidId", winning.bid().id().toString())
                    .containsEntry("finalPrice", 120.0)
                    .containsEntry("version", 3);
            assertThat(status.get("winner")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                    .containsEntry("id", luis.toString())
                    .containsEntry("displayName", "Luis Buyer")
                    .doesNotContainKey("email");
        }
        assertThat(firstTab.poll(1500, TimeUnit.MILLISECONDS)).isNull();
    }

    @Test
    void aClientCannotPublishAFakePrice() throws Exception {
        Auction auction = publish();
        String topic = "/topic/auctions/" + auction.id() + "/price";
        BlockingQueue<Map<String, Object>> victim = subscribe(connect(), topic);
        StompSession attacker = connect();
        waitForSubscriptions();

        attacker.send(topic, Map.of("type", "price", "currentPrice", 1));

        assertThat(victim.poll(1, TimeUnit.SECONDS)).isNull();
    }
}