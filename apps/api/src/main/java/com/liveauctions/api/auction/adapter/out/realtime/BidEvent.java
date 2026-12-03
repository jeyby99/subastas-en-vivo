package com.liveauctions.api.auction.adapter.out.realtime;

import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.BidStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** JSON of the OpenAPI "BidEvent" schema, sent to /topic/auctions/{id}/bids. */
record BidEvent(String type, UUID auctionId, BidPayload bid, long version) {

    static BidEvent of(Auction auction, Bid bid) {
        return new BidEvent("bid", auction.id(), new BidPayload(bid.id(), bid.auctionId(), bid.bidderId(),
                bid.bidderName(), bid.amount(), bid.status(), bid.idempotencyKey(), bid.createdAt()),
                auction.version());
    }

    /** Same fields as the OpenAPI "Bid" schema. */
    record BidPayload(UUID id, UUID auctionId, UUID bidderId, String bidderName, BigDecimal amount,
                      BidStatus status, String idempotencyKey, Instant createdAt) {
    }
}