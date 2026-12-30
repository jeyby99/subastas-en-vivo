package com.liveauctions.api.auction.domain;

import java.math.BigDecimal;

/** The amount is below the minimum bid; {@link #minimum()} tells the client the lowest valid amount. */
public class BidTooLowException extends BidRejectedException {

    private final BigDecimal minimum;

    public BidTooLowException(BigDecimal minimum) {
        super(BidRejection.BID_TOO_LOW, "The bid must be at least " + minimum.toPlainString() + ".");
        this.minimum = minimum;
    }

    public BigDecimal minimum() {
        return minimum;
    }
}