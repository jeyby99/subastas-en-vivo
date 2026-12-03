package com.liveauctions.api.auction.application.port.in;

import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Bid;

/**
 * The result of placing a bid: the bid, the auction after it, and whether it was a retry
 * of an earlier request with the same Idempotency-Key (then nothing new was saved).
 */
public record BidPlacement(Bid bid, Auction auction, boolean replayed) {
}