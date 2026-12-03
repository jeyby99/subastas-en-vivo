package com.liveauctions.api.auction.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** An auction as the rest of the application sees it, already saved. */
public record Auction(
        UUID id,
        Seller seller,
        String title,
        String description,
        Category category,
        String imageUrl,
        BigDecimal startingPrice,
        BigDecimal currentPrice,
        BigDecimal minimumRaise,
        int bidCount,
        UUID leaderId,
        UUID winnerBidId,
        AuctionStatus status,
        Instant closesAt,
        long version,
        Instant createdAt) {

    /** The first bid may equal the starting price; later bids must beat the current price by the minimum raise. */
    public BigDecimal minimumBid() {
        return bidCount == 0 ? startingPrice : currentPrice.add(minimumRaise);
    }

    /** Open means OPEN status and the server time is still before the closing time. */
    public boolean isOpenAt(Instant now) {
        return status == AuctionStatus.OPEN && now.isBefore(closesAt);
    }

    /** Checks the ADR-0002 rules in order; throws the first one that fails. */
    public void requireAcceptsBid(UUID bidderId, BigDecimal amount, Instant now) {
        if (!isOpenAt(now)) {
            throw new AuctionClosedException();
        }
        if (seller.id().equals(bidderId)) {
            throw new SellerCannotBidException();
        }
        BigDecimal minimum = minimumBid();
        if (amount.compareTo(minimum) < 0) {
            throw new BidTooLowException(minimum);
        }
    }
}