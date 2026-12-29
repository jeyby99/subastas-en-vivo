package com.liveauctions.api.auction.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.application.port.out.AuctionQueries;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionNotFoundException;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.Seller;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The query side (GPW-227) against an in-memory AuctionQueries with one auction and no bids. */
class AuctionQueryServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-27T15:00:00Z");
    private static final Auction AUCTION = new Auction(UUID.randomUUID(),
            new Seller(UUID.randomUUID(), "Ana", "Quito"), "Vintage camera", "Works fine", Category.CAMERAS, null,
            new BigDecimal("100.00"), new BigDecimal("100.00"), new BigDecimal("5.00"), 0, null, null,
            AuctionStatus.OPEN, NOW.plusSeconds(3600), 1, NOW);

    private final AuctionQueryService service = new AuctionQueryService(new AuctionQueries() {
        @Override
        public List<Auction> search(AuctionFilter filter) {
            return List.of(AUCTION);
        }

        @Override
        public Optional<Auction> findById(UUID id) {
            return Optional.of(AUCTION).filter(auction -> auction.id().equals(id));
        }

        @Override
        public List<Bid> history(UUID auctionId) {
            return List.of();
        }
    });

    @Test
    void answersTheThreeQueriesFromTheQueryPort() {
        assertThat(service.list(new AuctionFilter(null, null, null))).containsExactly(AUCTION);
        assertThat(service.get(AUCTION.id())).isEqualTo(AUCTION);
        assertThat(service.history(AUCTION.id())).isEmpty();
    }

    @Test
    void reportsAnUnknownAuctionInsteadOfAnEmptyHistory() {
        assertThatThrownBy(() -> service.get(UUID.randomUUID())).isInstanceOf(AuctionNotFoundException.class);
        assertThatThrownBy(() -> service.history(UUID.randomUUID())).isInstanceOf(AuctionNotFoundException.class);
    }
}
