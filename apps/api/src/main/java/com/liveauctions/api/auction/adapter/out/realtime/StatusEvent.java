package com.liveauctions.api.auction.adapter.out.realtime;

import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionOutcome;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Winner;
import com.liveauctions.api.payment.domain.PaymentStatus;
import java.math.BigDecimal;
import java.util.UUID;

/** JSON of the OpenAPI "StatusEvent" schema, sent to /topic/auctions/{id}/status. */
record StatusEvent(String type, UUID auctionId, AuctionStatus status, AuctionOutcome outcome, UUID winnerBidId,
                   Winner winner, BigDecimal finalPrice, PaymentStatus paymentStatus, long version) {

    static StatusEvent of(Auction auction) {
        return new StatusEvent("status", auction.id(), auction.status(), auction.outcome(), auction.winnerBidId(),
                auction.winner(), auction.finalPrice(), auction.paymentStatus(), auction.version());
    }
}
