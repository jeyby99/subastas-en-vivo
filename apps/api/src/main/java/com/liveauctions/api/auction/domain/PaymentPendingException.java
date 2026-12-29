package com.liveauctions.api.auction.domain;

import java.util.UUID;

/** The bidder won an auction and its charge was declined (BR-013). {@link #auctionId()} is the one to pay first. */
public class PaymentPendingException extends BidRejectedException {

    private final UUID auctionId;

    public PaymentPendingException(UUID auctionId) {
        super(BidRejection.PAYMENT_PENDING, "You have a pending payment. Pay it with another card to bid again.");
        this.auctionId = auctionId;
    }

    public UUID auctionId() {
        return auctionId;
    }
}
