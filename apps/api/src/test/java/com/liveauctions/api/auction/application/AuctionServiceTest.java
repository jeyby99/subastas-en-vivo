package com.liveauctions.api.auction.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.application.port.in.Publication;
import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionNotFoundException;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.IdempotencyKeyReusedException;
import com.liveauctions.api.auction.domain.InvalidAuctionException;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.auction.domain.Seller;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/** The use cases run against an in-memory repository: no Spring, no database. */
class AuctionServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-03T15:00:00Z");
    private static final UUID SELLER = UUID.randomUUID();

    private final InMemoryAuctions repository = new InMemoryAuctions();
    private final List<Auction> published = new ArrayList<>();
    private Instant now = NOW;

    private final Clock clock = new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    };

    private final Transactions transactions = new Transactions() {
        @Override
        public <T> T inTransaction(Supplier<T> work) {
            return work.get();
        }
    };

    private final AuctionEvents events = new AuctionEvents() {
        @Override
        public void bidAccepted(Auction auction, Bid bid) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void auctionClosed(Auction auction) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void auctionPublished(Auction auction) {
            published.add(auction);
        }
    };

    private final AuctionService service = new AuctionService(repository, transactions, events, clock);

    private static NewAuction newAuction(Instant closesAt) {
        return new NewAuction("Vintage camera", "Works fine", Category.CAMERAS,
                new BigDecimal("120"), closesAt, null);
    }

    @Test
    void publishesAnOpenAuctionWithTheStartingPriceAsCurrentPrice() {
        Auction auction = service.publish(SELLER, newAuction(NOW.plusSeconds(3600)), null).auction();

        assertThat(auction.status()).isEqualTo(AuctionStatus.OPEN);
        assertThat(auction.currentPrice()).isEqualByComparingTo("120.00");
        assertThat(auction.minimumRaise()).isEqualByComparingTo(NewAuction.MINIMUM_RAISE);
        assertThat(service.get(auction.id())).isEqualTo(auction);
    }

    @Test
    void doesNotSaveAnAuctionThatClosesTooSoon() {
        assertThatThrownBy(() -> service.publish(SELLER, newAuction(NOW.plusSeconds(10)), null))
                .isInstanceOf(InvalidAuctionException.class);

        assertThat(repository.saved).isEmpty();
    }

    @Test
    void aRepeatWithTheSameKeyReturnsTheFirstAuctionAndPublishesOneEvent() {
        Publication first = service.publish(SELLER, newAuction(NOW.plusSeconds(3600)), "key-1");
        Publication repeat = service.publish(SELLER, newAuction(NOW.plusSeconds(3600)), "key-1");

        assertThat(first.replayed()).isFalse();
        assertThat(repeat.replayed()).isTrue();
        assertThat(repeat.auction()).isEqualTo(first.auction());
        assertThat(repository.saved).hasSize(1);
        assertThat(published).containsExactly(first.auction());
    }

    @Test
    void aRepeatAfterTheClosingTimeStillReturnsTheFirstAuction() {
        Publication first = service.publish(SELLER, newAuction(NOW.plusSeconds(120)), "key-1");
        now = NOW.plusSeconds(600);

        Publication repeat = service.publish(SELLER, newAuction(NOW.plusSeconds(120)), "key-1");

        assertThat(repeat.replayed()).isTrue();
        assertThat(repeat.auction()).isEqualTo(first.auction());
    }

    @Test
    void theSameKeyWithOtherDataIsRejectedAndSavesNothing() {
        service.publish(SELLER, newAuction(NOW.plusSeconds(3600)), "key-1");
        NewAuction other = new NewAuction("Another camera", "Works fine", Category.CAMERAS,
                new BigDecimal("120"), NOW.plusSeconds(3600), null);

        assertThatThrownBy(() -> service.publish(SELLER, other, "key-1"))
                .isInstanceOf(IdempotencyKeyReusedException.class);
        assertThat(repository.saved).hasSize(1);
    }

    @Test
    void anotherSellerCanUseTheSameKeyAndNoKeyAlwaysPublishes() {
        service.publish(SELLER, newAuction(NOW.plusSeconds(3600)), "key-1");
        service.publish(UUID.randomUUID(), newAuction(NOW.plusSeconds(3600)), "key-1");
        service.publish(SELLER, newAuction(NOW.plusSeconds(3600)), null);
        service.publish(SELLER, newAuction(NOW.plusSeconds(3600)), " ");

        assertThat(repository.saved).hasSize(4);
        assertThat(published).hasSize(4);
    }

    @Test
    void rejectsAKeyLongerThan100Characters() {
        assertThatThrownBy(() -> service.publish(SELLER, newAuction(NOW.plusSeconds(3600)), "k".repeat(101)))
                .isInstanceOf(InvalidAuctionException.class);
    }

    @Test
    void reportsAnUnknownAuction() {
        assertThatThrownBy(() -> service.get(UUID.randomUUID()))
                .isInstanceOf(AuctionNotFoundException.class);
    }

    /** A fake adapter: the same port the JPA adapter implements, backed by a list. */
    private static final class InMemoryAuctions implements AuctionRepository {

        private final List<Auction> saved = new ArrayList<>();
        private final Map<String, KeyedAuction> byKey = new HashMap<>();

        @Override
        public List<Auction> search(AuctionFilter filter) {
            return List.copyOf(saved);
        }

        @Override
        public Optional<Auction> findById(UUID id) {
            return saved.stream().filter(a -> a.id().equals(id)).findFirst();
        }

        @Override
        public Auction create(UUID sellerId, NewAuction n, String idempotencyKey, String fingerprint) {
            Auction auction = new Auction(UUID.randomUUID(), new Seller(sellerId, "Ana", "Quito"),
                    n.title(), n.description(), n.category(), n.imageUrl(),
                    n.startingPrice(), n.startingPrice(), NewAuction.MINIMUM_RAISE, 0, null, null,
                    AuctionStatus.OPEN, n.closesAt(), 1, NOW);
            saved.add(auction);
            if (idempotencyKey != null) {
                byKey.put(sellerId + " " + idempotencyKey, new KeyedAuction(auction, fingerprint));
            }
            return auction;
        }

        @Override
        public Optional<KeyedAuction> lockSellerAndFindByKey(UUID sellerId, String idempotencyKey) {
            return Optional.ofNullable(byKey.get(sellerId + " " + idempotencyKey));
        }

        @Override
        public List<UUID> findDueIds(Instant now, int limit) {
            throw new UnsupportedOperationException();
        }
    }
}