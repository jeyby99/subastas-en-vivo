package com.liveauctions.api.auction.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A bid as the rest of the application sees it, already saved. */
public record Bid(
        UUID id,
        UUID auctionId,
        UUID bidderId,
        String bidderName,
        BigDecimal amount,
        BidStatus status,
        String idempotencyKey,
        Instant createdAt) {
}