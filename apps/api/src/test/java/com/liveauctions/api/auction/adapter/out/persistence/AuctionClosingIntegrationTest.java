package com.liveauctions.api.auction.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.application.port.in.BidPlacement;
import com.liveauctions.api.auction.application.port.in.CloseAuctionUseCase;
import com.liveauctions.api.auction.application.port.in.PlaceBidUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionQueries;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.application.port.out.BidRepository;
import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionClosedException;
import com.liveauctions.api.auction.domain.AuctionOutcome;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.auction.domain.NewBid;
import com.liveauctions.api.auction.domain.Winner;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * GPW-130 and GPW-131 against PostgreSQL 17 in Docker, through the real closing use case, lock and
 * transaction. The scheduler is off here, so each test decides when auctions close; the scheduler
 * itself is checked in RealtimeEventsTest.
 */
@SpringBootTest(properties = "app.closing.enabled=false")
@Import(TestcontainersConfiguration.class)
class AuctionClosingIntegrationTest {

    @Autowired
    private CloseAuctionUseCase closing;

    @Autowired
    private PlaceBidUseCase bidding;

    @Autowired
    private AuctionRepository auctions;

    @Autowired
    private AuctionQueries queries;

    @Autowired
    private BidRepository bids;

    @Autowired
    private Transactions transactions;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID createUser(String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into users (id, email, password_hash, display_name, city)
                values (?, ?, 'not-a-real-hash', ?, 'Quito')
                """, id, id + "@test.local", name);
        return id;
    }

    /** Starting price 120 and the default minimum raise of 5. */
    private Auction publish() {
        return auctions.create(createUser("Ana Seller"), new NewAuction("Vintage camera", "Good condition",
                Category.CAMERAS, new BigDecimal("120"), Instant.now().plus(2, ChronoUnit.HOURS), null));
    }

    private void makeDue(UUID auctionId) {
        jdbc.update("update auctions set closes_at = now() - interval '1 second' where id = ?", auctionId);
    }

    private Map<String, Object> row(UUID auctionId) {
        return jdbc.queryForMap(
                "select status, outcome, winner_bid_id, version from auctions where id = ?", auctionId);
    }

    private Map<UUID, String> bidStatuses(UUID auctionId) {
        Map<UUID, String> statuses = new HashMap<>();
        jdbc.query("select id, status from bids where auction_id = ?",
                rs -> { statuses.put(rs.getObject("id", UUID.class), rs.getString("status")); }, auctionId);
        return statuses;
    }

    @Test
    void theLeadingBidWinsEveryOtherBidLosesAndThePaymentIsStillPending() {
        Auction auction = publish();
        UUID luis = createUser("Luis Buyer");
        UUID sara = createUser("Sara Buyer");
        BidPlacement first = bidding.place(auction.id(), luis, new NewBid(new BigDecimal("120"), "key-1"));
        BidPlacement winning = bidding.place(auction.id(), sara, new NewBid(new BigDecimal("125"), "key-1"));
        makeDue(auction.id());

        closing.closeDueAuctions();

        Map<String, Object> row = row(auction.id());
        assertThat(row).containsEntry("status", "CLOSED")
                .containsEntry("outcome", "PENDING")
                .containsEntry("winner_bid_id", winning.bid().id())
                .containsEntry("version", winning.auction().version() + 1);
        assertThat(bidStatuses(auction.id())).containsExactlyInAnyOrderEntriesOf(Map.of(
                winning.bid().id(), "WON",
                first.bid().id(), "LOST"));

        Auction closed = auctions.findById(auction.id()).orElseThrow();
        assertThat(closed.winner()).isEqualTo(new Winner(sara, "Sara Buyer"));
        assertThat(closed.winner().id()).isNotEqualTo(auction.seller().id());
        assertThat(closed.finalPrice()).isEqualByComparingTo("125.00");
    }

    @Test
    void anAuctionWithoutBidsClosesWithoutASale() {
        Auction auction = publish();
        makeDue(auction.id());

        closing.closeDueAuctions();

        Map<String, Object> row = row(auction.id());
        assertThat(row).containsEntry("status", "CLOSED")
                .containsEntry("outcome", "CLOSED_WITHOUT_SALE")
                .containsEntry("version", 2L);
        assertThat(row.get("winner_bid_id")).isNull();
        Auction closed = auctions.findById(auction.id()).orElseThrow();
        assertThat(closed.winner()).isNull();
        assertThat(closed.finalPrice()).isNull();
    }

    @Test
    void anAuctionThatIsNotDueStaysOpen() {
        Auction auction = publish();

        closing.closeDueAuctions();

        assertThat(row(auction.id())).containsEntry("status", "OPEN").containsEntry("version", 1L);
    }

    @Test
    void aBidAfterTheCloseIsRejectedAndNotSaved() {
        Auction auction = publish();
        makeDue(auction.id());
        closing.closeDueAuctions();
        UUID luis = createUser("Luis Buyer");

        assertThatThrownBy(() -> bidding.place(auction.id(), luis, new NewBid(new BigDecimal("120"), "key-1")))
                .isInstanceOf(AuctionClosedException.class);
        assertThat(bidStatuses(auction.id())).isEmpty();
    }

    @Test
    void closingTwiceChangesNothingTheSecondTime() {
        Auction auction = publish();
        UUID luis = createUser("Luis Buyer");
        bidding.place(auction.id(), luis, new NewBid(new BigDecimal("120"), "key-1"));
        makeDue(auction.id());
        closing.closeDueAuctions();
        Map<String, Object> afterFirstRun = row(auction.id());
        Map<UUID, String> bidsAfterFirstRun = bidStatuses(auction.id());

        closing.closeDueAuctions();

        assertThat(row(auction.id())).isEqualTo(afterFirstRun);
        assertThat(bidStatuses(auction.id())).isEqualTo(bidsAfterFirstRun);
    }

    @Test
    void theCloseWaitsForATransactionHoldingTheAuctionLock() throws Exception {
        Auction auction = publish();
        makeDue(auction.id());
        CountDownLatch locked = new CountDownLatch(1);
        long holdMillis = 1500;

        // Another transaction (a bid being processed) holds the row lock of ADR-0002 for a while.
        CompletableFuture<Void> holder = CompletableFuture.runAsync(() -> transactions.inTransaction(() -> {
            bids.lockAuction(auction.id());
            locked.countDown();
            sleep(holdMillis);
            return null;
        }));
        assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();

        Instant start = Instant.now();
        closing.closeDueAuctions();
        Duration waited = Duration.between(start, Instant.now());

        holder.get(5, TimeUnit.SECONDS);
        assertThat(waited).isGreaterThanOrEqualTo(Duration.ofMillis(holdMillis - 300));
        assertThat(row(auction.id())).containsEntry("status", "CLOSED");
    }

    @Test
    void theListShowsTheWinnerAndTheFinalPriceOfClosedAuctions() {
        Auction auction = publish();
        UUID luis = createUser("Luis Buyer");
        bidding.place(auction.id(), luis, new NewBid(new BigDecimal("130"), "key-1"));
        makeDue(auction.id());
        closing.closeDueAuctions();

        List<Auction> closedOnes = queries.search(
                new AuctionFilter(AuctionStatus.CLOSED, null, null));

        assertThat(closedOnes).filteredOn(a -> a.id().equals(auction.id())).singleElement()
                .satisfies(a -> {
                    assertThat(a.outcome()).isEqualTo(AuctionOutcome.PENDING);
                    assertThat(a.winner()).isEqualTo(new Winner(luis, "Luis Buyer"));
                    assertThat(a.finalPrice()).isEqualByComparingTo("130.00");
                });
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
