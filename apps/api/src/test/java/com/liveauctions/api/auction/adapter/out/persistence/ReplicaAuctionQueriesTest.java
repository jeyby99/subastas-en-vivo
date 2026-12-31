package com.liveauctions.api.auction.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.application.port.in.BidFilter;
import com.liveauctions.api.auction.application.port.in.CloseAuctionUseCase;
import com.liveauctions.api.auction.application.port.in.PlaceBidUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.auction.domain.NewBid;
import com.liveauctions.api.payment.domain.PaymentStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * GPW-227: the SQL of the replica gives the same answers as the JPA queries of the primary. Both read the
 * same database here, so any difference comes from the queries.
 */
@SpringBootTest(properties = "app.closing.enabled=false")
@Import(TestcontainersConfiguration.class)
class ReplicaAuctionQueriesTest {

    @Autowired
    private AuctionQueryAdapter jpa;

    @Autowired
    private AuctionRepository auctions;

    @Autowired
    private PlaceBidUseCase bidding;

    @Autowired
    private CloseAuctionUseCase closing;

    @Autowired
    private JdbcTemplate jdbc;

    private ReplicaAuctionQueries sql;
    private UUID seller;
    private String tag;

    @BeforeEach
    void createSeller() {
        sql = new ReplicaAuctionQueries(jdbc);
        seller = createUser("Ana Seller");
        tag = "t" + seller.toString().substring(0, 8);
    }

    @Test
    void anOpenAuctionAndItsBids() {
        Auction auction = publish("Vintage camera", Category.CAMERAS, 2);
        bidding.place(auction.id(), createUser("Luis Buyer"), new NewBid(new BigDecimal("120"), "key-1"));
        bidding.place(auction.id(), createUser("Sara Buyer"), new NewBid(new BigDecimal("125.50"), "key-1"));

        assertThat(sql.findById(auction.id())).isPresent().isEqualTo(jpa.findById(auction.id()));
        assertThat(sql.history(auction.id())).hasSize(2).isEqualTo(jpa.history(auction.id()));
    }

    /** GPW-156, criterion 4: the limit is for each auction, not for all of them together. */
    @Test
    void theNewestBidsOfEachAuction() {
        UUID camera = publish("Vintage camera", Category.CAMERAS, 2).id();
        UUID guitar = publish("Acoustic guitar", Category.MUSIC, 2).id();
        UUID bike = publish("Road bike", Category.BIKES, 2).id();
        UUID luis = createUser("Luis Buyer");
        UUID sara = createUser("Sara Buyer");
        for (UUID auction : List.of(camera, guitar)) {
            bid(auction, luis, "120");
            bid(auction, sara, "130");
            bid(auction, luis, "140");
            bid(auction, sara, "150");
        }

        assertThat(amounts(Set.of(camera, guitar, bike), new BidFilter(null, 3), camera)).isEqualTo("150, 140, 130");
        assertThat(amounts(Set.of(camera, guitar, bike), new BidFilter(null, 3), guitar)).isEqualTo("150, 140, 130");
        assertThat(amounts(Set.of(camera, guitar, bike), new BidFilter(luis, 1), guitar)).isEqualTo("140");
        assertThat(amounts(Set.of(camera, guitar, bike), new BidFilter(null, 3), bike)).isEmpty();
        assertThat(amounts(Set.of(camera), new BidFilter(null, 100), guitar)).as("not asked for").isEmpty();
        assertThat(jpa.latestBids(Set.of(camera), new BidFilter(null, 100))).isEqualTo(jpa.history(camera));
        assertThat(jpa.latestBids(Set.of(camera), new BidFilter(createUser("Eva Buyer"), 1))).isEmpty();
    }

    private void bid(UUID auction, UUID bidder, String amount) {
        bidding.place(auction, bidder, new NewBid(new BigDecimal(amount), "key-" + amount));
    }

    private String amounts(Set<UUID> auctions, BidFilter filter, UUID auction) {
        List<Bid> bids = sql.latestBids(auctions, filter);
        assertThat(bids).isEqualTo(jpa.latestBids(auctions, filter));
        return bids.stream().filter(bid -> bid.auctionId().equals(auction))
                .map(bid -> bid.amount().toBigInteger().toString()).collect(Collectors.joining(", "));
    }

    @Test
    void aClosedAuctionWithItsWinnerAndTheStatusOfTheLastPayment() {
        Auction auction = publish("Vintage camera", Category.CAMERAS, 2);
        bidding.place(auction.id(), createUser("Luis Buyer"), new NewBid(new BigDecimal("120"), "key-1"));
        jdbc.update("update auctions set closes_at = now() - interval '1 second' where id = ?", auction.id());
        closing.closeDueAuctions();
        UUID winningBid = jpa.findById(auction.id()).orElseThrow().winnerBidId();
        pay(winningBid, 8, "FAILED");
        pay(winningBid, 9, "SUCCEEDED");

        Auction read = sql.findById(auction.id()).orElseThrow();

        assertThat(read).isEqualTo(jpa.findById(auction.id()).orElseThrow());
        assertThat(read.winner().displayName()).isEqualTo("Luis Buyer");
        assertThat(read.paymentStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
    }

    @Test
    void theSameFiltersInTheSameOrder() {
        publish("Vintage camera", Category.CAMERAS, 5);
        publish("Acoustic guitar", Category.MUSIC, 1);

        for (AuctionFilter filter : List.of(
                new AuctionFilter(null, null, null),
                new AuctionFilter(null, null, tag),
                new AuctionFilter(null, Category.MUSIC, tag),
                new AuctionFilter(AuctionStatus.OPEN, null, "GUITAR " + tag),
                new AuctionFilter(AuctionStatus.CLOSED, Category.MUSIC, tag),
                new AuctionFilter(null, null, tag + "%"),
                new AuctionFilter(null, null, "_" + tag.substring(1)),
                new AuctionFilter(null, null, "' or '1'='1"))) {
            assertThat(sql.search(filter)).as("%s", filter).isEqualTo(jpa.search(filter));
        }
        assertThat(sql.search(new AuctionFilter(null, null, tag))).hasSize(2);
        assertThat(sql.findById(UUID.randomUUID())).isEmpty();
    }

    private void pay(UUID bid, int attempt, String status) {
        jdbc.update("""
                insert into payment_attempts (id, bid_id, attempt_number, status, amount, currency)
                values (?, ?, ?, ?, 120, 'usd')
                """, UUID.randomUUID(), bid, attempt, status);
    }

    private Auction publish(String title, Category category, long closesInHours) {
        return auctions.create(seller, new NewAuction(title + " " + tag, "Good condition", category,
                new BigDecimal("120"), Instant.now().plus(closesInHours, ChronoUnit.HOURS), null));
    }

    private UUID createUser(String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into users (id, email, password_hash, display_name, city)
                values (?, ?, 'not-a-real-hash', ?, 'Quito')
                """, id, id + "@test.local", name);
        return id;
    }
}
