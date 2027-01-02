package com.liveauctions.api.auction.domain;

/** The bidder has no verified card (BR-001). */
public class CardRequiredException extends BidRejectedException {

    public CardRequiredException() {
        super(BidRejection.CARD_REQUIRED, "Register a card before you bid.");
    }
}
