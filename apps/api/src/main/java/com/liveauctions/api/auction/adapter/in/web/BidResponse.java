package com.liveauctions.api.auction.adapter.in.web;

import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.BidStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** JSON shape of the OpenAPI "Bid" schema. */
record BidResponse(
        UUID id,
        UUID auctionId,
        UUID bidderId,
        String bidderName,
        BigDecimal amount,
        BidStatus status,
        String idempotencyKey,
        Instant createdAt) {

    static BidResponse from(Bid bid) {
        return new BidResponse(bid.id(), bid.auctionId(), bid.bidderId(), bid.bidderName(),
                bid.amount(), bid.status(), bid.idempotencyKey(), bid.createdAt());
    }
}