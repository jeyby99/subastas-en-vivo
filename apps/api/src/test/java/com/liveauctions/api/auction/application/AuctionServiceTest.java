package com.liveauctions.api.auction.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionNotFoundException;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.InvalidAuctionException;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.auction.domain.Seller;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The use cases run against an in-memory repository: no Spring, no database. */
class AuctionServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-03T15:00:00Z");
    private static final UUID SELLER = UUID.randomUUID();

    private final InMemoryAuctions repository = new InMemoryAuctions();
    private final AuctionService service =
            new AuctionService(repository, Clock.fixed(NOW, ZoneOffset.UTC));

    private static NewAuction newAuction(Instant closesAt) {
        return new NewAuction("Vintage camera", "Works fine", Category.CAMERAS,
                new BigDecimal("120"), closesAt, null);
    }

    @Test
    void publishesAnOpenAuctionWithTheStartingPriceAsCurrentPrice() {
        Auction auction = service.publish(SELLER, newAuction(NOW.plusSeconds(3600)));

        assertThat(auction.status()).isEqualTo(AuctionStatus.OPEN);
        assertThat(auction.currentPrice()).isEqualByComparingTo("120.00");
        assertThat(auction.minimumRaise()).isEqualByComparingTo(NewAuction.MINIMUM_RAISE);
        assertThat(service.get(auction.id())).isEqualTo(auction);
    }

    @Test
    void doesNotSaveAnAuctionThatClosesTooSoon() {
        assertThatThrownBy(() -> service.publish(SELLER, newAuction(NOW.plusSeconds(10))))
                .isInstanceOf(InvalidAuctionException.class);

        assertThat(repository.saved).isEmpty();
    }

    @Test
    void reportsAnUnknownAuction() {
        assertThatThrownBy(() -> service.get(UUID.randomUUID()))
                .isInstanceOf(AuctionNotFoundException.class);
    }

    /** A fake adapter: the same port the JPA adapter implements, backed by a list. */
    private static final class InMemoryAuctions implements AuctionRepository {

        private final List<Auction> saved = new ArrayList<>();

        @Override
        public List<Auction> search(AuctionFilter filter) {
            return List.copyOf(saved);
        }

        @Override
        public Optional<Auction> findById(UUID id) {
            return saved.stream().filter(a -> a.id().equals(id)).findFirst();
        }

        @Override
        public Auction create(UUID sellerId, NewAuction n) {
            Auction auction = new Auction(UUID.randomUUID(), new Seller(sellerId, "Ana", "Quito"),
                    n.title(), n.description(), n.category(), n.imageUrl(),
                    n.startingPrice(), n.startingPrice(), NewAuction.MINIMUM_RAISE, 0, null, null,
                    AuctionStatus.OPEN, n.closesAt(), 1, NOW);
            saved.add(auction);
            return auction;
        }

        @Override
        public List<UUID> findDueIds(Instant now, int limit) {
            throw new UnsupportedOperationException();
        }
    }
}