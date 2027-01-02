package com.liveauctions.api.auction.domain;

import com.liveauctions.api.payment.domain.PaymentStep;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * One moment in the story of an auction (GPW-149). The same moment always gets the same id, so the trail
 * keeps it once. It has the ids of the people, never their names or e-mails.
 *
 * @param version the version of the auction at that moment; null for a rejected bid, which does not change it
 */
public record AuditEvent(String id, UUID auctionId, Type type, Instant at, Long version, Map<String, String> detail) {

    public enum Type { AUCTION_PUBLISHED, BID_ACCEPTED, BID_REJECTED, AUCTION_CLOSED, PAYMENT_CHANGED, SALE_DECIDED }

    public static AuditEvent published(Auction auction) {
        return of(auction, Type.AUCTION_PUBLISHED, "", auction.createdAt(), Map.of(
                "sellerId", auction.seller().id().toString(),
                "startingPrice", text(auction.startingPrice()),
                "closesAt", auction.closesAt().toString()));
    }

    public static AuditEvent bidAccepted(Auction auction, Bid bid) {
        return of(auction, Type.BID_ACCEPTED, ":" + bid.id(), bid.createdAt(), Map.of(
                "bidId", bid.id().toString(),
                "userId", bid.bidderId().toString(),
                "amount", text(bid.amount())));
    }

    /** The id is the one of its record in PostgreSQL. */
    public static AuditEvent bidRejected(RejectedBid bid) {
        return new AuditEvent(bid.auctionId() + ":" + Type.BID_REJECTED + ":" + bid.id(), bid.auctionId(),
                Type.BID_REJECTED, bid.at(), null, Map.of(
                        "userId", bid.bidderId().toString(),
                        "amount", text(bid.amount()),
                        "reason", bid.reason().name()));
    }

    /** Without the outcome: a payment change also brings a closed auction here, and it must be the same event. */
    public static AuditEvent closed(Auction auction) {
        return of(auction, Type.AUCTION_CLOSED, "", auction.closesAt(), auction.winner() == null ? Map.of() : Map.of(
                "winnerId", auction.winner().id().toString(),
                "winnerBidId", auction.winnerBidId().toString(),
                "finalPrice", text(auction.finalPrice())));
    }

    /** The auction was sold, or it ended without a sale. Only when the outcome is no longer PENDING. */
    public static AuditEvent saleDecided(Auction auction, Instant at) {
        return of(auction, Type.SALE_DECIDED, ":" + auction.outcome(), at, Map.of("outcome", auction.outcome().name()));
    }

    public static AuditEvent paymentChanged(Auction auction, PaymentStep step) {
        return of(auction, Type.PAYMENT_CHANGED, ":" + step.bidId() + ":" + step.attemptNumber() + ":" + step.status(),
                step.at(), Map.of(
                        "bidId", step.bidId().toString(),
                        "attempt", String.valueOf(step.attemptNumber()),
                        "status", step.status().name(),
                        "amount", text(step.amount())));
    }

    private static AuditEvent of(Auction auction, Type type, String which, Instant at, Map<String, String> detail) {
        return new AuditEvent(auction.id() + ":" + type + which, auction.id(), type, at, auction.version(), detail);
    }

    /** Text, because a JSON number can lose cents. */
    private static String text(BigDecimal amount) {
        return amount.setScale(2).toPlainString();
    }
}
