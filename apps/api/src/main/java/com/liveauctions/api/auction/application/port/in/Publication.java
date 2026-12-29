package com.liveauctions.api.auction.application.port.in;

import com.liveauctions.api.auction.domain.Auction;

/**
 * The result of publishing: the auction, and whether it was a retry of an earlier request with the same
 * Idempotency-Key (then nothing new was saved), as BidPlacement does for bids (GPW-229).
 */
public record Publication(Auction auction, boolean replayed) {
}
