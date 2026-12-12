package com.liveauctions.api.auction.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.auction.application.port.in.BidHistoryUseCase;
import com.liveauctions.api.auction.application.port.in.BidPlacement;
import com.liveauctions.api.auction.application.port.in.PlaceBidUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.BidStatus;
import com.liveauctions.api.auction.domain.BidTooLowException;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.auction.domain.NewBid;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/** The whole bidding flow against PostgreSQL 17 in Docker: real lock, real transaction. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class BiddingPersistenceTest {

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

    private Auction publish() {
        return auctions.create(createUser("Ana Seller"), new NewAuction("Vintage camera", "Good condition",
                Category.CAMERAS, new BigDecimal("120"), Instant.now().plus(2, ChronoUnit.HOURS), null));
    }

    @Test
    void aNewBidOutbidsTheLeaderAndTheHistoryListsTheNewestFirst() {
        Auction auction = publish();
        UUID luis = createUser("Luis Buyer");
        UUID sara = createUser("Sara Buyer");

        bidding.place(auction.id(), luis, new NewBid(new BigDecimal("120"), "key-1"));
        BidPlacement second = bidding.place(auction.id(), sara, new NewBid(new BigDecimal("125"), "key-1"));

        assertThat(second.auction().currentPrice()).isEqualByComparingTo("125.00");
        assertThat(second.auction().bidCount()).isEqualTo(2);
        assertThat(second.auction().leaderId()).isEqualTo(sara);
        assertThat(second.auction().version()).isEqualTo(3);

        List<Bid> bids = history.history(auction.id());
        assertThat(bids).extracting(Bid::bidderName).containsExactly("Sara Buyer", "Luis Buyer");
        assertThat(bids).extracting(Bid::status).containsExactly(BidStatus.ACCEPTED, BidStatus.OUTBID);
    }

    @Test
    void aRetryReturnsTheOriginalBidWithoutSavingAnother() {
        Auction auction = publish();
        UUID luis = createUser("Luis Buyer");

        BidPlacement first = bidding.place(auction.id(), luis, new NewBid(new BigDecimal("120"), "key-1"));
        BidPlacement retry = bidding.place(auction.id(), luis, new NewBid(new BigDecimal("120"), "key-1"));

        assertThat(retry.replayed()).isTrue();
        assertThat(retry.bid().id()).isEqualTo(first.bid().id());
        assertThat(history.history(auction.id())).hasSize(1);
    }

    @Test
    void tenParallelBidsOfTheSameAmountAcceptExactlyOne() throws Exception {
        Auction auction = publish();
        List<UUID> buyers = IntStream.range(0, 10).mapToObj(i -> createUser("Buyer " + i)).toList();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(buyers.size());
        long accepted = 0;
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (UUID buyer : buyers) {
                results.add(pool.submit(() -> {
                    start.await();
                    try {
                        bidding.place(auction.id(), buyer, new NewBid(new BigDecimal("120"), "key-" + buyer));
                        return true;
                    } catch (BidTooLowException rejected) {
                        return false;
                    }
                }));
            }
            start.countDown();
            for (Future<Boolean> result : results) {
                if (result.get(30, TimeUnit.SECONDS)) {
                    accepted++;
                }
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(accepted).isEqualTo(1);
        Auction after = auctions.findById(auction.id()).orElseThrow();
        assertThat(after.bidCount()).isEqualTo(1);
        assertThat(after.version()).isEqualTo(2);
    }
}