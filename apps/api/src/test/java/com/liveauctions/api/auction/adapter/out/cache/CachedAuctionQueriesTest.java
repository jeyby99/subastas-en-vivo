package com.liveauctions.api.auction.adapter.out.cache;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.application.port.in.BidFilter;
import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.auction.application.port.out.AuctionQueries;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionOutcome;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.BidStatus;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.Seller;
import com.liveauctions.api.auction.domain.Winner;
import com.liveauctions.api.payment.domain.PaymentStatus;
import com.liveauctions.api.shared.web.ReadSources;
import com.liveauctions.api.shared.web.ReadSources.Source;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * GPW-148 with a real Valkey, a replica that never gets the changes and a clock that the test moves: the
 * worst case of criterion 4 of GPW-227. No answer may show the old price, and the cache must not keep it.
 */
@Testcontainers
class CachedAuctionQueriesTest {

    @Container
    private static final GenericContainer<?> VALKEY =
            new GenericContainer<>("valkey/valkey:8-alpine").withExposedPorts(6379);

    private static final Instant NOW = Instant.parse("2026-12-28T15:00:00.123456Z");
    private static final AuctionFilter ALL = AuctionFilter.none();

    private final TestClock clock = new TestClock();
    private final List<Source> answeredBy = new ArrayList<>();
    private final ReadSources sources = new ReadSources() {
        @Override
        public void answeredBy(Source source) {
            answeredBy.add(source);
        }
    };
    private final Database primary = new Database();
    /** Like ReplicaFirstAuctionQueries, it says that the replica answered. */
    private final Database replica = new Database() {
        @Override
        void read() {
            super.read();
            sources.answeredBy(Source.REPLICA);
        }
    };
    private final Auction before = auction(0, "100.00");
    private final Auction after = withBid(before);
    private final Bid bid = new Bid(UUID.randomUUID(), before.id(), after.leaderId(), "Luis", new BigDecimal("120.50"),
            BidStatus.ACCEPTED, "key-1", NOW);

    private AuctionCache cache;
    private AuctionQueries queries;

    @BeforeEach
    void connect() throws Exception {
        VALKEY.execInContainer("valkey-cli", "flushall");
        cache = new AuctionCache("redis://" + VALKEY.getHost() + ":" + VALKEY.getMappedPort(6379), clock);
        queries = new CachedAuctionQueries(cache, replica, primary, sources);
        primary.auction = before;
        replica.auction = before;
    }

    @AfterEach
    void disconnect() {
        cache.close();
    }

    @Test
    void theSecondReadOfEachQueryComesFromTheCache() {
        replica.auction = after;
        replica.bids = List.of(bid);

        readEverything();
        answeredBy.clear();

        assertThat(queries.findById(before.id())).contains(after);
        assertThat(queries.search(ALL)).containsExactly(after);
        assertThat(queries.history(before.id())).containsExactly(bid);
        assertThat(answeredBy).containsExactly(Source.CACHE, Source.CACHE, Source.CACHE);
    }

    @Test
    void aClosedAuctionComesBackWithItsWinnerAndItsPayment() {
        Auction closed = new Auction(before.id(), after.seller(), after.title(), after.description(), after.category(),
                "https://example.test/photo.jpg", after.startingPrice(), after.currentPrice(), after.minimumRaise(), 1,
                after.leaderId(), bid.id(), AuctionStatus.CLOSED, AuctionOutcome.SOLD,
                new Winner(after.leaderId(), "Luis"), PaymentStatus.SUCCEEDED, NOW, 4, NOW);
        replica.auction = closed;

        queries.findById(before.id());

        assertThat(queries.findById(before.id())).contains(closed);
        assertThat(answeredBy).containsExactly(Source.REPLICA, Source.CACHE);
    }

    @Test
    void eachFilterIsAnotherAnswer() {
        queries.search(ALL);
        queries.search(new AuctionFilter(AuctionStatus.OPEN, null, null));
        queries.search(new AuctionFilter(null, Category.CAMERAS, null));

        assertThat(answeredBy).hasSize(3).containsOnly(Source.REPLICA);
    }

    /** The text "null" and no text have the same key: one person could empty the catalogue of everybody. */
    @Test
    void theSearchOfTheWordNullIsNotTheCompleteList() {
        AuctionFilter wordNull = new AuctionFilter(null, null, "null");

        assertThat(queries.search(wordNull)).isEmpty();
        assertThat(queries.search(ALL)).containsExactly(before);
        assertThat(queries.search(wordNull)).isEmpty();
    }

    @Test
    void aSearchWithTextIsNotSaved() throws Exception {
        AuctionFilter camera = new AuctionFilter(null, null, "camera");

        assertThat(queries.search(camera)).containsExactly(before);
        assertThat(queries.search(camera)).containsExactly(before);

        assertThat(answeredBy).containsExactly(Source.REPLICA, Source.REPLICA);
        assertThat(VALKEY.execInContainer("valkey-cli", "dbsize").getStdout().strip()).isEqualTo("0");
    }

    /** It is not saved, but it follows the same rule: after a bid nobody sees the old price. */
    @Test
    void afterABidASearchWithTextReadsThePrimary() {
        primary.auction = after;
        cache.changed(before.id());

        assertThat(queries.search(new AuctionFilter(null, null, "camera"))).containsExactly(after);
        assertThat(answeredBy).containsExactly(Source.PRIMARY);
    }

    /** GPW-156: the same rule for the bids of several auctions. */
    @Test
    void theBidsOfSeveralAuctionsAreNotSavedAndAfterABidTheyComeFromThePrimary() throws Exception {
        BidFilter newest = new BidFilter(null, 1);
        assertThat(queries.latestBids(Set.of(before.id()), newest)).isEmpty();
        assertThat(VALKEY.execInContainer("valkey-cli", "dbsize").getStdout().strip()).isEqualTo("0");

        primary.bids = List.of(bid);
        cache.changed(before.id());

        assertThat(queries.latestBids(Set.of(before.id()), newest)).containsExactly(bid);
        assertThat(answeredBy).containsExactly(Source.REPLICA, Source.PRIMARY);
    }

    @Test
    void afterABidNobodySeesTheOldPriceAlthoughTheReplicaIsBehind() {
        readEverything();
        primary.auction = after;
        primary.bids = List.of(bid);
        cache.changed(before.id());
        answeredBy.clear();

        assertThat(queries.findById(before.id())).contains(after);
        assertThat(queries.search(ALL)).containsExactly(after);
        assertThat(queries.history(before.id())).containsExactly(bid);
        assertThat(answeredBy).as("the replica may be behind").containsOnly(Source.PRIMARY);

        // The answer of the primary is saved: a busy auction does not send every read to it.
        answeredBy.clear();
        assertThat(queries.findById(before.id())).contains(after);
        assertThat(answeredBy).containsExactly(Source.CACHE);
    }

    @Test
    void fiveSecondsAfterAChangeTheReplicaAnswersAgain() {
        cache.changed(before.id());
        clock.now = NOW.plusMillis(4_900);
        queries.findById(before.id());
        clock.now = NOW.plusMillis(5_100);
        queries.history(before.id());

        assertThat(answeredBy).containsExactly(Source.PRIMARY, Source.REPLICA);
    }

    /** The query began before the bid and ends after it, so its answer has the old price. */
    @Test
    void aSlowQueryDoesNotBringTheOldPriceBack() {
        replica.whileReading = () -> {
            primary.auction = after;
            cache.changed(before.id());
        };
        assertThat(queries.findById(before.id())).contains(before);

        assertThat(queries.findById(before.id())).contains(after);
        assertThat(answeredBy).containsExactly(Source.REPLICA, Source.PRIMARY);
    }

    /** The same with a query on the primary, between two bids that are close to each other. */
    @Test
    void aSlowQueryOnThePrimaryDoesNotHideTheNextBid() {
        cache.changed(before.id());
        primary.whileReading = () -> {
            primary.auction = after;
            clock.now = NOW.plusMillis(1);
            cache.changed(before.id());
        };
        queries.findById(before.id());
        primary.whileReading = () -> { };

        assertThat(queries.findById(before.id())).contains(after);
    }

    @Test
    void aChangeLeavesTheOtherAuctionsInTheCache() {
        queries.findById(before.id());

        cache.changed(UUID.randomUUID());
        queries.findById(before.id());

        assertThat(answeredBy).containsExactly(Source.REPLICA, Source.CACHE);
    }

    @Test
    void nothingIsKeptLongerThanThirtySeconds() throws Exception {
        readEverything();
        cache.changed(UUID.randomUUID());
        queries.search(ALL);

        for (String key : List.of(AuctionCache.auction(before.id()), AuctionCache.LISTS)) {
            String seconds = VALKEY.execInContainer("valkey-cli", "ttl", key).getStdout().strip();
            assertThat(Integer.parseInt(seconds)).as(key).isBetween(1, 30);
        }
    }

    @Test
    void anAuctionThatDoesNotExistIsNotSaved() throws Exception {
        assertThat(queries.findById(UUID.randomUUID())).isEmpty();

        assertThat(VALKEY.execInContainer("valkey-cli", "dbsize").getStdout().strip()).isEqualTo("0");
    }

    @Test
    void anAnswerOfAnotherVersionOfTheApiCountsAsNotFound() throws Exception {
        VALKEY.execInContainer("valkey-cli", "hset", AuctionCache.auction(before.id()), "auction", "{\"id\":7}");

        assertThat(queries.findById(before.id())).contains(before);
        assertThat(answeredBy).containsExactly(Source.REPLICA);
    }

    @Test
    void withoutValkeyTheQueriesReadThePrimaryAndTheEventsDoNotFail() {
        try (AuctionCache unreachable = new AuctionCache("redis://localhost:1", clock)) {
            queries = new CachedAuctionQueries(unreachable, replica, primary, sources);
            AuctionEvents events = new CacheClearingAuctionEvents(unreachable);

            queries.search(new AuctionFilter(null, null, "camera"));
            readEverything();
            events.bidAccepted(after, bid);
            events.auctionPublished(after);
            events.auctionClosed(after);
        }

        assertThat(answeredBy).hasSize(4).containsOnly(Source.PRIMARY);
    }

    /** A bid that could not clear the cache: what it left there has expired when the cache is used again. */
    @Test
    void afterAFailureTheCacheIsNotUsedUntilItsAnswersHaveExpired() {
        try (AuctionCache unreachable = new AuctionCache("redis://localhost:1", clock)) {
            queries = new CachedAuctionQueries(unreachable, replica, primary, sources);
            unreachable.changed(before.id());
            clock.now = NOW.plusSeconds(29);

            assertThat(unreachable.find("any", "any", null).changed()).isNull();
        }
        assertThat(AuctionCache.LIFE).isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    void eachEventClearsTheCache() {
        AuctionEvents events = new CacheClearingAuctionEvents(cache);
        List<Runnable> changes = List.of(() -> events.bidAccepted(after, bid), () -> events.auctionPublished(after),
                () -> events.auctionClosed(after));
        for (Runnable change : changes) {
            primary.auction = before;
            cache.changed(before.id());
            assertThat(queries.findById(before.id())).contains(before);
            primary.auction = after;

            change.run();

            assertThat(queries.findById(before.id())).contains(after);
        }
    }

    private void readEverything() {
        queries.findById(before.id());
        queries.search(ALL);
        queries.history(before.id());
    }

    private static Auction auction(int bids, String price) {
        return new Auction(UUID.randomUUID(), new Seller(UUID.randomUUID(), "Ana", "Quito"), "Vintage camera", null,
                Category.CAMERAS, null, new BigDecimal("100.00"), new BigDecimal(price), new BigDecimal("5.00"), bids,
                null, null, AuctionStatus.OPEN, NOW.plusSeconds(3600), 1, NOW);
    }

    private static Auction withBid(Auction auction) {
        return new Auction(auction.id(), auction.seller(), auction.title(), auction.description(), auction.category(),
                auction.imageUrl(), auction.startingPrice(), new BigDecimal("120.50"), auction.minimumRaise(), 1,
                UUID.randomUUID(), null, auction.status(), auction.closesAt(), 2, auction.createdAt());
    }

    /** A database with one auction. */
    private static class Database implements AuctionQueries {

        private Auction auction;
        private List<Bid> bids = List.of();
        /** What happens between the moment when the query reads and the moment when it answers. */
        private Runnable whileReading = () -> { };

        void read() {
            whileReading.run();
        }

        @Override
        public List<Auction> search(AuctionFilter filter) {
            boolean matches = filter.q() == null || auction.title().contains(filter.q());
            List<Auction> answer = matches ? List.of(auction) : List.of();
            read();
            return answer;
        }

        @Override
        public Optional<Auction> findById(UUID id) {
            Optional<Auction> answer = Optional.of(auction).filter(found -> found.id().equals(id));
            read();
            return answer;
        }

        @Override
        public List<Bid> history(UUID auctionId) {
            List<Bid> answer = bids;
            read();
            return answer;
        }

        @Override
        public List<Bid> latestBids(Set<UUID> auctionIds, BidFilter filter) {
            return history(auctionIds.iterator().next());
        }
    }

    private static class TestClock extends Clock {

        private Instant now = NOW;

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
