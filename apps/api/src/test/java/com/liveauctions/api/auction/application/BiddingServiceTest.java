package com.liveauctions.api.auction.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.liveauctions.api.auction.application.port.in.BidPlacement;
import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.application.port.out.BidRepository;
import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionNotFoundException;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.BidStatus;
import com.liveauctions.api.auction.domain.BidRejectedException;
import com.liveauctions.api.auction.domain.RejectedBid;
import com.liveauctions.api.auction.domain.BidTooLowException;
import com.liveauctions.api.auction.domain.CardRequiredException;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.auction.domain.IdempotencyKeyReusedException;
import com.liveauctions.api.auction.domain.NewBid;
import com.liveauctions.api.auction.domain.PaymentPendingException;
import com.liveauctions.api.auction.domain.Seller;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/** The bidding flow against in-memory fakes: no Spring, no database. */
class BiddingServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-03T15:00:00Z");
    private static final UUID SELLER = UUID.randomUUID();
    private static final UUID BUYER = UUID.randomUUID();

    private final InMemoryStore store = new InMemoryStore();
    private final CountingTransactions transactions = new CountingTransactions();
    private final RecordingEvents events = new RecordingEvents();
    /** The record of the rejected bids. */
    private final List<RejectedBid> rejected = new ArrayList<>();
    private boolean recordFails;
    /** User id → the auction they must pay. */
    private final Map<UUID, UUID> unpaid = new HashMap<>();
    /** The users who must register a card first. */
    private final Set<UUID> withoutCard = new HashSet<>();
    private final BiddingService service = new BiddingService(store, store,
            userId -> Optional.ofNullable(unpaid.get(userId)), withoutCard::contains, this::saveRejected, transactions,
            events, Clock.fixed(NOW, ZoneOffset.UTC));

    private void saveRejected(RejectedBid bid) {
        assertThat(transactions.open).isTrue();
        if (recordFails) {
            throw new IllegalStateException("simulated database failure");
        }
        rejected.add(bid);
    }

    /** GPW-80, criterion 1: every rule, and the server time. */
    @Test
    void eachRejectedBidLeavesItsRecordInAnotherTransaction() {
        Auction auction = openAuction();
        Auction closed = openAuction(NOW);
        UUID owes = UUID.randomUUID();
        unpaid.put(owes, UUID.randomUUID());

        reject(auction, BUYER, "99.99");
        reject(auction, SELLER, "100");
        reject(closed, BUYER, "100");
        reject(auction, owes, "100");
        UUID noCard = UUID.randomUUID();
        withoutCard.add(noCard);
        reject(auction, noCard, "100");

        assertThat(rejected).extracting(bid -> String.join(" ", bid.auctionId().toString(), bid.bidderId().toString(),
                bid.amount().toPlainString(), bid.reason().name(), bid.at().toString())).containsExactly(
                auction.id() + " " + BUYER + " 99.99 BID_TOO_LOW " + NOW,
                auction.id() + " " + SELLER + " 100.00 SELLER_CANNOT_BID " + NOW,
                closed.id() + " " + BUYER + " 100.00 AUCTION_CLOSED " + NOW,
                auction.id() + " " + owes + " 100.00 PAYMENT_PENDING " + NOW,
                auction.id() + " " + noCard + " 100.00 CARD_REQUIRED " + NOW);
        assertThat(transactions.count).isEqualTo(10);
        // GPW-149: the same ones, told after their record is saved.
        assertThat(events.rejected).isEqualTo(rejected);
        assertThat(events.publishedInsideTransaction).isFalse();
    }

    private void reject(Auction auction, UUID bidder, String amount) {
        assertThatThrownBy(() -> service.place(auction.id(), bidder, new NewBid(new BigDecimal(amount), "key-1")))
                .isInstanceOf(BidRejectedException.class);
    }

    @Test
    void aRecordThatFailsDoesNotChangeTheAnswerAndNobodyIsTold() {
        Auction auction = openAuction();
        recordFails = true;

        assertThatThrownBy(() -> service.place(auction.id(), BUYER, new NewBid(new BigDecimal("99.99"), "key-1")))
                .isInstanceOf(BidTooLowException.class);
        assertThat(events.rejected).isEmpty();
    }

    @Test
    void anAcceptedBidItsRetryAndAReusedKeyLeaveNoRecord() {
        Auction auction = openAuction();
        service.place(auction.id(), BUYER, new NewBid(new BigDecimal("100"), "key-1"));
        service.place(auction.id(), BUYER, new NewBid(new BigDecimal("100"), "key-1"));
        assertThatThrownBy(() -> service.place(auction.id(), BUYER, new NewBid(new BigDecimal("110"), "key-1")))
                .isInstanceOf(IdempotencyKeyReusedException.class);

        assertThat(rejected).isEmpty();
    }

    private Auction openAuction() {
        return openAuction(NOW.plusSeconds(3600));
    }

    private Auction openAuction(Instant closesAt) {
        Auction auction = new Auction(UUID.randomUUID(), new Seller(SELLER, "Ana", "Quito"),
                "Vintage camera", "Works fine", Category.CAMERAS, null,
                new BigDecimal("100.00"), new BigDecimal("100.00"), new BigDecimal("5.00"),
                0, null, null, AuctionStatus.OPEN, closesAt, 1, NOW);
        store.auctions.put(auction.id(), auction);
        return auction;
    }

    /** GPW-86: also in an auction that they could not win, so the reason is always the payment. */
    @Test
    void aBidderWithADeclinedPurchaseCannotBidUntilTheyNoLongerHaveIt() {
        Auction auction = openAuction();
        UUID toPay = UUID.randomUUID();
        unpaid.put(BUYER, toPay);

        assertThatThrownBy(() -> service.place(auction.id(), BUYER, new NewBid(new BigDecimal("1"), "key-1")))
                .isInstanceOfSatisfying(PaymentPendingException.class,
                        e -> assertThat(e.auctionId()).isEqualTo(toPay));
        assertThat(events.published).isEmpty();
        service.place(auction.id(), UUID.randomUUID(), new NewBid(new BigDecimal("100"), "key-1"));

        unpaid.clear();
        assertThat(service.place(auction.id(), BUYER, new NewBid(new BigDecimal("105"), "key-1")).replayed()).isFalse();
    }

    /** GPW-66, BR-001. */
    @Test
    void aBidderWithoutACardCannotBidUntilTheyRegisterOne() {
        Auction auction = openAuction();
        withoutCard.add(BUYER);
        NewBid bid = new NewBid(new BigDecimal("100"), "key-1");

        assertThatThrownBy(() -> service.place(auction.id(), BUYER, bid)).isInstanceOf(CardRequiredException.class);
        assertThat(store.bids).isEmpty();
        assertThat(events.published).isEmpty();

        withoutCard.clear();
        assertThat(service.place(auction.id(), BUYER, bid).replayed()).isFalse();
    }

    /** Nobody is asked for a card for a bid that the auction refuses anyway. */
    @Test
    void theRulesOfTheAuctionComeBeforeTheCard() {
        Auction auction = openAuction();
        withoutCard.addAll(List.of(BUYER, SELLER));

        reject(auction, BUYER, "99.99");
        reject(auction, SELLER, "100");

        assertThat(rejected).extracting(each -> each.reason().name()).containsExactly("BID_TOO_LOW", "SELLER_CANNOT_BID");
    }

    /** A bid accepted before the rule: the answer that was lost must not change. */
    @Test
    void aBidderWithoutACardWhoRepeatsAnAcceptedBidGetsTheOriginalOne() {
        Auction auction = openAuction();
        NewBid bid = new NewBid(new BigDecimal("100"), "key-1");
        BidPlacement first = service.place(auction.id(), BUYER, bid);
        withoutCard.add(BUYER);

        assertThat(service.place(auction.id(), BUYER, bid).bid().id()).isEqualTo(first.bid().id());
    }

    @Test
    void aBlockedBidderWhoRepeatsAnAcceptedBidGetsTheOriginalOne() {
        Auction auction = openAuction();
        NewBid bid = new NewBid(new BigDecimal("100"), "key-1");
        BidPlacement first = service.place(auction.id(), BUYER, bid);
        unpaid.put(BUYER, UUID.randomUUID());

        BidPlacement retry = service.place(auction.id(), BUYER, bid);

        assertThat(retry.replayed()).isTrue();
        assertThat(retry.bid().id()).isEqualTo(first.bid().id());
    }

    @Test
    void acceptsTheFirstBidInsideOneTransactionAndPublishesItAfterwards() {
        Auction auction = openAuction();

        BidPlacement placement = service.place(auction.id(), BUYER,
                new NewBid(new BigDecimal("100"), "key-1"));

        assertThat(placement.replayed()).isFalse();
        assertThat(placement.bid().status()).isEqualTo(BidStatus.ACCEPTED);
        assertThat(placement.auction().currentPrice()).isEqualByComparingTo("100.00");
        assertThat(placement.auction().bidCount()).isEqualTo(1);
        assertThat(placement.auction().leaderId()).isEqualTo(BUYER);
        assertThat(placement.auction().version()).isEqualTo(2);
        assertThat(transactions.count).isEqualTo(1);
        assertThat(events.published).containsExactly(placement.bid());
        assertThat(events.publishedInsideTransaction).isFalse();
    }

    @Test
    void aRetryWithTheSameKeyReturnsTheOriginalBidAndPublishesNothingNew() {
        Auction auction = openAuction();

        BidPlacement first = service.place(auction.id(), BUYER,
                new NewBid(new BigDecimal("100"), "key-1"));
        BidPlacement retry = service.place(auction.id(), BUYER,
                new NewBid(new BigDecimal("100"), "key-1"));

        assertThat(retry.replayed()).isTrue();
        assertThat(retry.bid().id()).isEqualTo(first.bid().id());
        assertThat(store.bids).hasSize(1);
        assertThat(events.published).hasSize(1);
    }

    @Test
    void theSameKeyWithAnotherAmountIsRejectedButTheSameAmountWithMoreZerosIsARetry() {
        Auction auction = openAuction();
        BidPlacement first = service.place(auction.id(), BUYER, new NewBid(new BigDecimal("105"), "key-1"));

        assertThatThrownBy(() -> service.place(auction.id(), BUYER, new NewBid(new BigDecimal("110"), "key-1")))
                .isInstanceOf(IdempotencyKeyReusedException.class);
        BidPlacement retry = service.place(auction.id(), BUYER, new NewBid(new BigDecimal("105.00"), "key-1"));

        assertThat(retry.replayed()).isTrue();
        assertThat(retry.bid().id()).isEqualTo(first.bid().id());
        assertThat(store.bids).hasSize(1);
        assertThat(events.published).hasSize(1);
    }

    @Test
    void aRejectedBidSavesAndPublishesNothing() {
        Auction auction = openAuction();

        assertThatThrownBy(() -> service.place(auction.id(), BUYER,
                new NewBid(new BigDecimal("99.99"), "key-1")))
                .isInstanceOf(BidTooLowException.class);

        assertThat(store.bids).isEmpty();
        assertThat(events.published).isEmpty();
    }

    @Test
    void reportsAnUnknownAuction() {
        UUID unknown = UUID.randomUUID();

        assertThatThrownBy(() -> service.place(unknown, BUYER, new NewBid(BigDecimal.TEN, "key-1")))
                .isInstanceOf(AuctionNotFoundException.class);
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

    /** Records the published bids and whether a transaction was still open at that moment. */
    private final class RecordingEvents implements AuctionEvents {

        private final List<Bid> published = new ArrayList<>();
        private final List<RejectedBid> rejected = new ArrayList<>();
        private boolean publishedInsideTransaction;

        @Override
        public void bidAccepted(Auction auction, Bid bid) {
            published.add(bid);
            publishedInsideTransaction |= transactions.open;
        }

        @Override
        public void bidRejected(RejectedBid bid) {
            rejected.add(bid);
            publishedInsideTransaction |= transactions.open;
        }

        @Override
        public void auctionClosed(Auction auction) {
            throw new UnsupportedOperationException("bidding never closes an auction");
        }
    }

    /** One fake for both ports, as both share the same database in the real app. */
    private static final class InMemoryStore implements AuctionRepository, BidRepository {

        private final Map<UUID, Auction> auctions = new HashMap<>();
        private final List<Bid> bids = new ArrayList<>();

        @Override
        public Optional<Auction> findById(UUID id) {
            return Optional.ofNullable(auctions.get(id));
        }

        @Override
        public Auction create(UUID sellerId, NewAuction newAuction, String idempotencyKey, String fingerprint) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<KeyedAuction> lockSellerAndFindByKey(UUID sellerId, String idempotencyKey) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<UUID> findDueIds(Instant now, int limit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void close(Auction auction) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Auction> lockAuction(UUID auctionId) {
            return findById(auctionId);
        }

        @Override
        public Optional<Bid> findRetry(UUID auctionId, UUID bidderId, String idempotencyKey) {
            return bids.stream()
                    .filter(b -> b.auctionId().equals(auctionId)
                            && b.bidderId().equals(bidderId)
                            && b.idempotencyKey().equals(idempotencyKey))
                    .findFirst();
        }

        @Override
        public Bid accept(Auction a, UUID bidderId, NewBid newBid, Instant now) {
            Bid bid = new Bid(UUID.randomUUID(), a.id(), bidderId, "Luis", newBid.amount(),
                    BidStatus.ACCEPTED, newBid.idempotencyKey(), now);
            bids.add(bid);
            auctions.put(a.id(), new Auction(a.id(), a.seller(), a.title(), a.description(),
                    a.category(), a.imageUrl(), a.startingPrice(), newBid.amount(), a.minimumRaise(),
                    a.bidCount() + 1, bidderId, a.winnerBidId(), a.status(), a.closesAt(),
                    a.version() + 1, a.createdAt()));
            return bid;
        }
    }
}