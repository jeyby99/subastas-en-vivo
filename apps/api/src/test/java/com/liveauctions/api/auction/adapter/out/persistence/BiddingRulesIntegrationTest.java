package com.liveauctions.api.auction.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.auction.application.port.in.BidHistoryUseCase;
import com.liveauctions.api.auction.application.port.in.BidPlacement;
import com.liveauctions.api.auction.application.port.in.PlaceBidUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionClosedException;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.BidStatus;
import com.liveauctions.api.auction.domain.BidTooLowException;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.auction.domain.NewBid;
import com.liveauctions.api.auction.domain.SellerCannotBidException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * GPW-105: every rule of ADR-0002 checked against PostgreSQL 17 in Docker, through the real
 * bidding use case, lock and transaction. Rule 2 (closing under the same lock) is not covered
 * yet because the closing scheduler does not exist.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class BiddingRulesIntegrationTest {

    private static final List<BigDecimal> PRICE_LEVELS = List.of(
            new BigDecimal("120"), new BigDecimal("125"), new BigDecimal("130"), new BigDecimal("135"));

    @Autowired
    private PlaceBidUseCase bidding;

    @Autowired
    private BidHistoryUseCase history;

    @Autowired
    private AuctionRepository auctions;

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

    private int savedBids(UUID auctionId) {
        return jdbc.queryForObject("select count(*) from bids where auction_id = ?", Integer.class, auctionId);
    }

    // ---------------------------------------------------------------- Rule 1: checks inside the lock

    @Test
    void aBidAfterTheClosingTimeIsRejectedAndNotSaved() {
        Auction auction = publish();
        jdbc.update("update auctions set closes_at = now() - interval '1 minute' where id = ?", auction.id());
        UUID luis = createUser("Luis Buyer");

        assertThatThrownBy(() -> bidding.place(auction.id(), luis, new NewBid(new BigDecimal("120"), "key-1")))
                .isInstanceOf(AuctionClosedException.class);
        assertThat(savedBids(auction.id())).isZero();
    }

    @Test
    void aBidOnAClosedAuctionIsRejectedEvenBeforeItsClosingTime() {
        Auction auction = publish();
        jdbc.update("update auctions set status = 'CLOSED' where id = ?", auction.id());
        UUID luis = createUser("Luis Buyer");

        assertThatThrownBy(() -> bidding.place(auction.id(), luis, new NewBid(new BigDecimal("120"), "key-1")))
                .isInstanceOf(AuctionClosedException.class);
        assertThat(savedBids(auction.id())).isZero();
    }

    @Test
    void theSellerCannotBidOnTheirOwnAuction() {
        Auction auction = publish();

        assertThatThrownBy(() -> bidding.place(auction.id(), auction.seller().id(),
                new NewBid(new BigDecimal("120"), "key-1")))
                .isInstanceOf(SellerCannotBidException.class);
        assertThat(savedBids(auction.id())).isZero();
    }

    @Test
    void aBidBelowTheCurrentPricePlusTheMinimumRaiseIsRejected() {
        Auction auction = publish();
        UUID luis = createUser("Luis Buyer");
        UUID sara = createUser("Sara Buyer");
        bidding.place(auction.id(), luis, new NewBid(new BigDecimal("120"), "key-1"));

        assertThatThrownBy(() -> bidding.place(auction.id(), sara, new NewBid(new BigDecimal("124.99"), "key-1")))
                .isInstanceOf(BidTooLowException.class);
        BidPlacement accepted = bidding.place(auction.id(), sara, new NewBid(new BigDecimal("125"), "key-2"));

        assertThat(accepted.auction().currentPrice()).isEqualByComparingTo("125.00");
        assertThat(savedBids(auction.id())).isEqualTo(2);
    }

    // ---------------------------------------------------------------- Rule 3: idempotent retries

    @Test
    void twoBiddersWithTheSameIdempotencyKeyDoNotCollide() {
        Auction auction = publish();
        UUID luis = createUser("Luis Buyer");
        UUID sara = createUser("Sara Buyer");

        BidPlacement first = bidding.place(auction.id(), luis, new NewBid(new BigDecimal("120"), "shared-key"));
        BidPlacement second = bidding.place(auction.id(), sara, new NewBid(new BigDecimal("125"), "shared-key"));

        assertThat(second.replayed()).isFalse();
        assertThat(second.bid().id()).isNotEqualTo(first.bid().id());
        assertThat(savedBids(auction.id())).isEqualTo(2);
    }

    @Test
    void theDatabaseRejectsASecondBidWithTheSameBidderAndKey() {
        Auction auction = publish();
        UUID luis = createUser("Luis Buyer");
        bidding.place(auction.id(), luis, new NewBid(new BigDecimal("120"), "key-1"));

        assertThatThrownBy(() -> jdbc.update("""
                insert into bids (auction_id, user_id, amount, status, idempotency_key)
                values (?, ?, 125, 'ACCEPTED', 'key-1')
                """, auction.id(), luis))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(savedBids(auction.id())).isEqualTo(1);
    }

    // ---------------------------------------------------------------- Rule 4: the winner belongs to the auction

    @Test
    void theWinningBidMustBelongToTheSameAuction() {
        Auction auction = publish();
        Auction other = publish();
        UUID luis = createUser("Luis Buyer");
        BidPlacement ownBid = bidding.place(auction.id(), luis, new NewBid(new BigDecimal("120"), "key-1"));
        BidPlacement otherBid = bidding.place(other.id(), luis, new NewBid(new BigDecimal("120"), "key-1"));

        assertThatThrownBy(() -> jdbc.update("update auctions set winner_bid_id = ? where id = ?",
                otherBid.bid().id(), auction.id()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.update("update auctions set winner_bid_id = ? where id = ?",
                ownBid.bid().id(), auction.id())).isEqualTo(1);
    }

    // ---------------------------------------------------------------- Concurrency under the lock

    @Test
    void twentyParallelBidsOnFourPriceLevelsAcceptAtMostOnePerLevel() throws Exception {
        Auction auction = publish();
        List<UUID> buyers = new ArrayList<>();
        List<BigDecimal> amounts = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            buyers.add(createUser("Buyer " + i));
            amounts.add(PRICE_LEVELS.get(i % PRICE_LEVELS.size()));
        }

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(buyers.size());
        Map<BigDecimal, Integer> acceptedPerLevel = new HashMap<>();
        int accepted = 0;
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < buyers.size(); i++) {
                UUID buyer = buyers.get(i);
                BigDecimal amount = amounts.get(i);
                results.add(pool.submit(() -> {
                    start.await();
                    try {
                        bidding.place(auction.id(), buyer, new NewBid(amount, "key-" + buyer));
                        return true;
                    } catch (BidTooLowException rejected) {
                        return false;
                    }
                }));
            }
            start.countDown();
            for (int i = 0; i < results.size(); i++) {
                if (results.get(i).get(30, TimeUnit.SECONDS)) {
                    accepted++;
                    acceptedPerLevel.merge(amounts.get(i), 1, Integer::sum);
                }
            }
        } finally {
            pool.shutdownNow();
        }

        // Never two accepted bids at the same price, and the highest level always wins once.
        assertThat(acceptedPerLevel.values()).allMatch(count -> count == 1);
        assertThat(acceptedPerLevel).containsEntry(new BigDecimal("135"), 1);

        Auction after = auctions.findById(auction.id()).orElseThrow();
        assertThat(after.currentPrice()).isEqualByComparingTo("135.00");
        assertThat(after.bidCount()).isEqualTo(accepted);
        assertThat(after.version()).isEqualTo(1 + accepted);
        assertThat(savedBids(auction.id())).isEqualTo(accepted);

        // The saved history only ever goes up, and only the last bid leads. When the 135 bid
        // runs first it is the only accepted bid, so the list of outbid bids can be empty.
        List<Bid> bids = history.history(auction.id());
        assertThat(bids).extracting(Bid::amount).isSortedAccordingTo((a, b) -> b.compareTo(a));
        assertThat(bids.get(0).status()).isEqualTo(BidStatus.ACCEPTED);
        assertThat(bids.subList(1, bids.size())).extracting(Bid::status)
                .allMatch(status -> status == BidStatus.OUTBID);
    }
}
