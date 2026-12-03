package com.liveauctions.api.auction.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** An auction as the rest of the application sees it, already saved. */
public record Auction(
        UUID id,
        Seller seller,
        String title,
        String description,
        Category category,
        String imageUrl,
        BigDecimal startingPrice,
        BigDecimal currentPrice,
        BigDecimal minimumRaise,
        int bidCount,
        UUID leaderId,
        UUID winnerBidId,
        AuctionStatus status,
        Instant closesAt,
        long version,
        Instant createdAt) {
}