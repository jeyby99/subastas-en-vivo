package com.liveauctions.api.auction.domain;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The ADR-0002 rules, checked on the domain alone. */
class AuctionBiddingTest {

    private static final Instant NOW = Instant.parse("2026-12-03T15:00:00Z");
    private static final UUID SELLER = UUID.randomUUID();
    private static final UUID BUYER = UUID.randomUUID();

    private static Auction auction(AuctionStatus status, int bidCount, String currentPrice, Instant closesAt) {
        return new Auction(UUID.randomUUID(), new Seller(SELLER, "Ana", "Quito"), "Vintage camera",
                "A description", Category.CAMERAS, null, new BigDecimal("100.00"),
                new BigDecimal(currentPrice), new BigDecimal("5.00"), bidCount, null, null,
                status, closesAt, 0, NOW.minusSeconds(3600));
    }

    @Test
    void theFirstBidMayEqualTheStartingPrice() {
        Auction open = auction(AuctionStatus.OPEN, 0, "100.00", NOW.plusSeconds(60));

        assertThatCode(() -> open.requireAcceptsBid(BUYER, new BigDecimal("100.00"), NOW))
                .doesNotThrowAnyException();
    }

    @Test
    void laterBidsMustBeatTheCurrentPriceByTheMinimumRaise() {
        Auction withBids = auction(AuctionStatus.OPEN, 2, "120.00", NOW.plusSeconds(60));

        assertThatThrownBy(() -> withBids.requireAcceptsBid(BUYER, new BigDecimal("124.99"), NOW))
                .isInstanceOf(BidTooLowException.class)
                .extracting("minimum").isEqualTo(new BigDecimal("125.00"));
    }

    @Test
    void rejectsBidsWhenNotOpenOrAfterTheClosingTime() {
        Auction expired = auction(AuctionStatus.OPEN, 0, "100.00", NOW);
        Auction closed = auction(AuctionStatus.CLOSED, 0, "100.00", NOW.plusSeconds(60));

        assertThatThrownBy(() -> expired.requireAcceptsBid(BUYER, new BigDecimal("200.00"), NOW))
                .isInstanceOf(AuctionClosedException.class);
        assertThatThrownBy(() -> closed.requireAcceptsBid(BUYER, new BigDecimal("200.00"), NOW))
                .isInstanceOf(AuctionClosedException.class);
    }

    @Test
    void theSellerCannotBidOnTheirOwnAuction() {
        Auction open = auction(AuctionStatus.OPEN, 0, "100.00", NOW.plusSeconds(60));

        assertThatThrownBy(() -> open.requireAcceptsBid(SELLER, new BigDecimal("200.00"), NOW))
                .isInstanceOf(SellerCannotBidException.class);
    }
}