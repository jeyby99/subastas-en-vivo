package com.liveauctions.api.auction.adapter.out.realtime;

import com.liveauctions.api.auction.domain.Auction;
import java.math.BigDecimal;
import java.util.UUID;

/** JSON of the OpenAPI "PriceEvent" schema, sent to /topic/auctions/{id}/price. */
record PriceEvent(String type, UUID auctionId, BigDecimal currentPrice, int bidCount, UUID leaderId, long version) {

    static PriceEvent of(Auction auction) {
        return new PriceEvent("price", auction.id(), auction.currentPrice(), auction.bidCount(),
                auction.leaderId(), auction.version());
    }
}