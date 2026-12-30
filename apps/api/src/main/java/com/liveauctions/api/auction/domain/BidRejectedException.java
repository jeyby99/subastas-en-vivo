package com.liveauctions.api.auction.domain;

/** A bid that broke a rule of the auction. Its record is kept (GPW-80). */
public abstract class BidRejectedException extends RuntimeException {

    private final BidRejection reason;

    protected BidRejectedException(BidRejection reason, String message) {
        super(message);
        this.reason = reason;
    }

    public BidRejection reason() {
        return reason;
    }
}
