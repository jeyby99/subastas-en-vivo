package com.liveauctions.api.auction.application.port.out;

import java.util.UUID;

/**
 * What follows a close with a winner (GPW-133): charging the winning bid. Called after the closing
 * commit and outside the row lock, so the payment provider never slows down bids.
 */
public interface WinnerPayments {

    /** Nothing to do, e.g. in unit tests of closing alone. */
    WinnerPayments NONE = auctionId -> { };

    void chargeWinner(UUID auctionId);
}
