package com.liveauctions.api.auction.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.application.port.out.BidRepository;
import com.liveauctions.api.auction.application.port.out.ClosingNotices;
import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.auction.application.port.out.WinnerPayments;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionOutcome;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.auction.domain.NewBid;
import com.liveauctions.api.auction.domain.Seller;
import com.liveauctions.api.auction.domain.Winner;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/** The closing flow of GPW-130 and GPW-131 against in-memory fakes: no Spring, no database. */
class ClosingServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-08T15:00:00Z");
    private static final UUID SELLER = UUID.randomUUID();
    private static final UUID BUYER = UUID.randomUUID();

    private final InMemoryStore store = new InMemoryStore();
    private final CountingTransactions transactions = new CountingTransactions();
    private final RecordingEvents events = new RecordingEvents();
    private final List<UUID> charged = new ArrayList<>();
    private boolean chargedInsideTransaction;
    private boolean chargeFails;
    private final WinnerPayments payments = auctionId -> {
        chargedInsideTransaction |= transactions.open;
        charged.add(auctionId);
        if (chargeFails) {
            throw new IllegalStateException("simulated payments failure");
        }
    };
    private final List<Auction> noticed = new ArrayList<>();
    private boolean noticedInsideTransaction;
    private boolean firstNoticeFails;
    private final ClosingNotices firstNotice = closed -> {
        if (firstNoticeFails) {
            throw new IllegalStateException("simulated notice failure");
        }
    };
    private final ClosingNotices secondNotice = closed -> {
        noticedInsideTransaction |= transactions.open;
        noticed.add(closed);
    };
    private final ClosingService service = new ClosingService(store, store, transactions, events,
            Clock.fixed(NOW, ZoneOffset.UTC), payments, List.of(firstNotice, secondNotice));

    private Auction save(int bidCount, Instant closesAt) {
        Auction auction = new Auction(UUID.randomUUID(), new Seller(SELLER, "Ana", "Quito"),
                "Vintage camera", "Works fine", Category.CAMERAS, null,
                new BigDecimal("100.00"), new BigDecimal("130.00"), new BigDecimal("5.00"),
                bidCount, bidCount == 0 ? null : BUYER, null, AuctionStatus.OPEN, closesAt, 4, NOW.minusSeconds(3600));
        store.auctions.put(auction.id(), auction);
        return auction;
    }

    @Test
    void closesADueAuctionWithBidsAndRecordsItsWinner() {
        Auction auction = save(3, NOW.minusSeconds(1));

        int closed = service.closeDueAuctions();

        Auction result = store.auctions.get(auction.id());
        assertThat(closed).isEqualTo(1);
        assertThat(result.status()).isEqualTo(AuctionStatus.CLOSED);
        assertThat(result.outcome()).isEqualTo(AuctionOutcome.PENDING);
        assertThat(result.winner()).isEqualTo(new Winner(BUYER, "Luis"));
        assertThat(result.winner().id()).isNotEqualTo(SELLER);
        assertThat(result.finalPrice()).isEqualByComparingTo("130.00");
        assertThat(result.version()).isEqualTo(5);
    }

    @Test
    void closesADueAuctionWithoutBidsWithoutASale() {
        Auction auction = save(0, NOW);

        service.closeDueAuctions();

        Auction result = store.auctions.get(auction.id());
        assertThat(result.status()).isEqualTo(AuctionStatus.CLOSED);
        assertThat(result.outcome()).isEqualTo(AuctionOutcome.CLOSED_WITHOUT_SALE);
        assertThat(result.winner()).isNull();
        assertThat(result.finalPrice()).isNull();
    }

    @Test
    void publishesTheStatusOnceAndOnlyAfterTheCommit() {
        Auction auction = save(3, NOW.minusSeconds(1));

        service.closeDueAuctions();

        assertThat(events.closed).extracting(Auction::id).containsExactly(auction.id());
        assertThat(events.publishedInsideTransaction).isFalse();
        assertThat(transactions.count).isEqualTo(1);
    }

    @Test
    void aSecondRunChangesNothingAndPublishesNothing() {
        Auction auction = save(3, NOW.minusSeconds(1));
        service.closeDueAuctions();
        Auction afterFirstRun = store.auctions.get(auction.id());

        int closedAgain = service.closeDueAuctions();

        assertThat(closedAgain).isZero();
        assertThat(store.auctions.get(auction.id())).isEqualTo(afterFirstRun);
        assertThat(events.closed).hasSize(1);
    }

    @Test
    void anAuctionClosedByAnotherRunBetweenTheQueryAndTheLockIsSkipped() {
        Auction auction = save(3, NOW.minusSeconds(1));
        // The due query still lists it, but inside the lock it is already closed.
        store.staleDueIds.add(auction.id());
        service.closeDueAuctions();

        int closedAgain = service.closeDueAuctions();

        assertThat(closedAgain).isZero();
        assertThat(store.closeCalls).isEqualTo(1);
        assertThat(events.closed).hasSize(1);
    }

    @Test
    void leavesAuctionsThatAreNotDueOpen() {
        Auction auction = save(3, NOW.plusSeconds(1));

        int closed = service.closeDueAuctions();

        assertThat(closed).isZero();
        assertThat(store.auctions.get(auction.id()).status()).isEqualTo(AuctionStatus.OPEN);
        assertThat(events.closed).isEmpty();
    }

    @Test
    void aFailingAuctionDoesNotStopTheOthersAndPublishesNothing() {
        Auction broken = save(3, NOW.minusSeconds(2));
        Auction fine = save(0, NOW.minusSeconds(1));
        store.failing.add(broken.id());

        int closed = service.closeDueAuctions();

        assertThat(closed).isEqualTo(1);
        assertThat(store.auctions.get(broken.id()).status()).isEqualTo(AuctionStatus.OPEN);
        assertThat(store.auctions.get(fine.id()).status()).isEqualTo(AuctionStatus.CLOSED);
        assertThat(events.closed).extracting(Auction::id).containsExactly(fine.id());
    }

    @Test
    void chargesOnlyTheWinnerAndOnlyAfterTheCommit() {
        Auction withWinner = save(3, NOW.minusSeconds(2));
        save(0, NOW.minusSeconds(1));

        service.closeDueAuctions();
        service.closeDueAuctions();

        assertThat(charged).containsExactly(withWinner.id());
        assertThat(chargedInsideTransaction).isFalse();
    }

    @Test
    void aFailingChargeDoesNotUndoTheClose() {
        Auction auction = save(3, NOW.minusSeconds(1));
        chargeFails = true;

        int closed = service.closeDueAuctions();

        assertThat(closed).isEqualTo(1);
        assertThat(store.auctions.get(auction.id()).status()).isEqualTo(AuctionStatus.CLOSED);
        assertThat(events.closed).hasSize(1);
    }

    @Test
    void givesOneNoticeOfEachCloseAndOnlyAfterTheCommit() {
        Auction withWinner = save(3, NOW.minusSeconds(2));
        Auction withoutBids = save(0, NOW.minusSeconds(1));
        save(3, NOW.plusSeconds(1));

        service.closeDueAuctions();
        service.closeDueAuctions();

        assertThat(noticed).containsExactly(store.auctions.get(withWinner.id()),
                store.auctions.get(withoutBids.id()));
        assertThat(noticed).extracting(Auction::status).containsOnly(AuctionStatus.CLOSED);
        assertThat(noticedInsideTransaction).isFalse();
    }

    @Test
    void aFailingNoticeStopsNeitherTheOthersNorTheChargeNorTheNextClose() {
        Auction first = save(3, NOW.minusSeconds(2));
        Auction second = save(3, NOW.minusSeconds(1));
        firstNoticeFails = true;

        int closed = service.closeDueAuctions();

        assertThat(closed).isEqualTo(2);
        assertThat(charged).containsExactly(first.id(), second.id());
        assertThat(noticed).extracting(Auction::id).containsExactly(first.id(), second.id());
    }

    @Test
    void aFailingChargeDoesNotStopTheNotice() {
        Auction auction = save(3, NOW.minusSeconds(1));
        chargeFails = true;

        service.closeDueAuctions();

        assertThat(noticed).extracting(Auction::id).containsExactly(auction.id());
    }

    /** Runs the work directly, counts transactions and remembers whether one is open. */
    private static final class CountingTransactions implements Transactions {

        private int count;
        private boolean open;

        @Override
        public <T> T inTransaction(Supplier<T> work) {
            count++;
            open = true;
            try {
                return work.get();
            } finally {
                open = false;
            }
        }
    }

    /** Records the closed auctions and whether a transaction was still open at that moment. */
    private final class RecordingEvents implements AuctionEvents {

        private final List<Auction> closed = new ArrayList<>();
        private boolean publishedInsideTransaction;

        @Override
        public void bidAccepted(Auction auction, Bid bid) {
            throw new UnsupportedOperationException("closing never accepts a bid");
        }

        @Override
        public void auctionClosed(Auction auction) {
            closed.add(auction);
            publishedInsideTransaction |= transactions.open;
        }
    }

    /** One fake for both ports, as both share the same database in the real app. */
    private static final class InMemoryStore implements AuctionRepository, BidRepository {

        private final Map<UUID, Auction> auctions = new LinkedHashMap<>();
        private final Set<UUID> staleDueIds = new HashSet<>();
        private final Set<UUID> failing = new HashSet<>();
        private int closeCalls;

        @Override
        public List<UUID> findDueIds(Instant now, int limit) {
            return auctions.values().stream()
                    .filter(a -> a.isDueAt(now) || staleDueIds.contains(a.id()))
                    .map(Auction::id)
                    .limit(limit)
                    .toList();
        }

        @Override
        public Optional<Auction> lockAuction(UUID auctionId) {
            return Optional.ofNullable(auctions.get(auctionId));
        }

        @Override
        public void close(Auction a) {
            closeCalls++;
            if (failing.contains(a.id())) {
                throw new IllegalStateException("database unavailable");
            }
            Winner winner = a.bidCount() == 0 ? null : new Winner(a.leaderId(), "Luis");
            auctions.put(a.id(), new Auction(a.id(), a.seller(), a.title(), a.description(), a.category(),
                    a.imageUrl(), a.startingPrice(), a.currentPrice(), a.minimumRaise(), a.bidCount(),
                    a.leaderId(), winner == null ? null : UUID.randomUUID(), AuctionStatus.CLOSED,
                    a.outcomeWhenClosed(), winner, a.closesAt(), a.version() + 1, a.createdAt()));
        }

        @Override
        public Optional<Auction> findById(UUID id) {
            return Optional.ofNullable(auctions.get(id));
        }

        @Override
        public List<Auction> search(AuctionFilter filter) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Auction create(UUID sellerId, NewAuction newAuction) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Bid> findRetry(UUID auctionId, UUID bidderId, String idempotencyKey) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Bid accept(Auction auction, UUID bidderId, NewBid newBid, Instant now) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Bid> history(UUID auctionId) {
            throw new UnsupportedOperationException();
        }
    }
}
