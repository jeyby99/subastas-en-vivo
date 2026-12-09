package com.liveauctions.api.auction.domain;

/**
 * Result of an auction (Flow 02 of GPW-32). PENDING while it is open and, with a winner, until the
 * payment succeeds (GPW-133); SOLD once paid; CLOSED_WITHOUT_SALE when it closes with no bids.
 */
public enum AuctionOutcome {
    PENDING, SOLD, CLOSED_WITHOUT_SALE
}
