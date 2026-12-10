package com.liveauctions.api.auction.domain;

import com.liveauctions.api.payment.domain.PaymentStatus;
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
        AuctionOutcome outcome,
        Winner winner,
        PaymentStatus paymentStatus,
        Instant closesAt,
        long version,
        Instant createdAt) {

    /** A closed auction before any payment attempt (GPW-130, GPW-131): paymentStatus is null. */
    public Auction(UUID id, Seller seller, String title, String description, Category category, String imageUrl,
                   BigDecimal startingPrice, BigDecimal currentPrice, BigDecimal minimumRaise, int bidCount,
                   UUID leaderId, UUID winnerBidId, AuctionStatus status, AuctionOutcome outcome, Winner winner,
                   Instant closesAt, long version, Instant createdAt) {
        this(id, seller, title, description, category, imageUrl, startingPrice, currentPrice, minimumRaise,
                bidCount, leaderId, winnerBidId, status, outcome, winner, null, closesAt, version, createdAt);
    }

    /** An auction that has not closed yet: outcome PENDING and no winner. */
    public Auction(UUID id, Seller seller, String title, String description, Category category, String imageUrl,
                   BigDecimal startingPrice, BigDecimal currentPrice, BigDecimal minimumRaise, int bidCount,
                   UUID leaderId, UUID winnerBidId, AuctionStatus status, Instant closesAt, long version,
                   Instant createdAt) {
        this(id, seller, title, description, category, imageUrl, startingPrice, currentPrice, minimumRaise,
                bidCount, leaderId, winnerBidId, status, AuctionOutcome.PENDING, null, null, closesAt, version,
                createdAt);
    }

    /** Due means still OPEN although the server time has reached the closing time (GPW-130). */
    public boolean isDueAt(Instant now) {
        return status == AuctionStatus.OPEN && !now.isBefore(closesAt);
    }

    /**
     * Outcome right after closing (GPW-131): with no bids the auction closes without a sale; with bids
     * it stays PENDING until the winner pays (GPW-133).
     */
    public AuctionOutcome outcomeWhenClosed() {
        return bidCount == 0 ? AuctionOutcome.CLOSED_WITHOUT_SALE : AuctionOutcome.PENDING;
    }

    /** The amount of the winning bid, only once the auction is CLOSED with a winner; otherwise null. */
    public BigDecimal finalPrice() {
        return status == AuctionStatus.CLOSED && winner != null ? currentPrice : null;
    }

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