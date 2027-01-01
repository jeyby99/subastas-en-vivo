package com.liveauctions.api.auction.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A bid with a valid amount that broke a rule (GPW-80). */
public record RejectedBid(UUID id, UUID auctionId, UUID bidderId, BigDecimal amount, BidRejection reason, Instant at) {
}
