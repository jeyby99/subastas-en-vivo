package com.liveauctions.api.auction.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** GPW-130 and GPW-131: when an auction is due, and what its result is, checked on the domain alone. */
class AuctionClosingTest {

    private static final Instant NOW = Instant.parse("2026-12-08T15:00:00Z");
    private static final UUID SELLER = UUID.randomUUID();
    private static final UUID BUYER = UUID.randomUUID();

    private static Auction open(int bidCount, Instant closesAt) {
        return new Auction(UUID.randomUUID(), new Seller(SELLER, "Ana", "Quito"), "Vintage camera",
                "A description", Category.CAMERAS, null, new BigDecimal("100.00"), new BigDecimal("130.00"),
                new BigDecimal("5.00"), bidCount, bidCount == 0 ? null : BUYER, null, AuctionStatus.OPEN,
                closesAt, 1, NOW.minusSeconds(3600));
    }

    private static Auction closed(AuctionOutcome outcome, Winner winner) {
        return new Auction(UUID.randomUUID(), new Seller(SELLER, "Ana", "Quito"), "Vintage camera",
                "A description", Category.CAMERAS, null, new BigDecimal("100.00"), new BigDecimal("130.00"),
                new BigDecimal("5.00"), winner == null ? 0 : 3, winner == null ? null : winner.id(),
                winner == null ? null : UUID.randomUUID(), AuctionStatus.CLOSED, outcome, winner, NOW, 2,
                NOW.minusSeconds(3600));
    }

    @Test
    void anOpenAuctionIsDueFromItsClosingTimeOn() {
        assertThat(open(0, NOW.plusSeconds(1)).isDueAt(NOW)).isFalse();
        assertThat(open(0, NOW).isDueAt(NOW)).isTrue();
        assertThat(open(0, NOW.minusSeconds(1)).isDueAt(NOW)).isTrue();
    }

    @Test
    void aClosedAuctionIsNeverDueAgain() {
        assertThat(closed(AuctionOutcome.CLOSED_WITHOUT_SALE, null).isDueAt(NOW.plusSeconds(60))).isFalse();
    }

    @Test
    void withNoBidsItClosesWithoutASale() {
        assertThat(open(0, NOW).outcomeWhenClosed()).isEqualTo(AuctionOutcome.CLOSED_WITHOUT_SALE);
    }

    @Test
    void withBidsTheOutcomeStaysPendingUntilThePayment() {
        assertThat(open(2, NOW).outcomeWhenClosed()).isEqualTo(AuctionOutcome.PENDING);
    }

    @Test
    void theFinalPriceIsTheWinningAmountOnlyOnceClosedWithAWinner() {
        assertThat(open(2, NOW).finalPrice()).isNull();
        assertThat(closed(AuctionOutcome.CLOSED_WITHOUT_SALE, null).finalPrice()).isNull();
        assertThat(closed(AuctionOutcome.PENDING, new Winner(BUYER, "Luis")).finalPrice())
                .isEqualByComparingTo("130.00");
    }

    @Test
    void aNewAuctionStartsPendingWithoutAWinner() {
        Auction auction = open(0, NOW.plusSeconds(60));

        assertThat(auction.outcome()).isEqualTo(AuctionOutcome.PENDING);
        assertThat(auction.winner()).isNull();
    }
}
