package com.liveauctions.api.auction.adapter.in.web;

import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionOutcome;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.Winner;
import com.liveauctions.api.payment.domain.PaymentStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** JSON shape of the OpenAPI "Auction" schema. The winner is public data only: id and display name. */
record AuctionResponse(
        UUID id,
        UUID sellerId,
        String sellerName,
        String sellerCity,
        String title,
        String description,
        Category category,
        String imageUrl,
        BigDecimal startingPrice,
        BigDecimal currentPrice,
        BigDecimal minimumRaise,
        int bidCount,
        int watchers,
        AuctionStatus status,
        Instant closesAt,
        UUID leaderId,
        UUID winnerBidId,
        AuctionOutcome outcome,
        Winner winner,
        BigDecimal finalPrice,
        PaymentStatus paymentStatus,
        long version,
        Instant createdAt) {

    /** Live presence is counted over STOMP (GPW-98); until then nobody is counted as watching. */
    private static final int NO_WATCHERS_YET = 0;

    static AuctionResponse from(Auction a) {
        return new AuctionResponse(
                a.id(),
                a.seller().id(),
                a.seller().name(),
                a.seller().city(),
                a.title(),
                a.description(),
                a.category(),
                a.imageUrl(),
                a.startingPrice(),
                a.currentPrice(),
                a.minimumRaise(),
                a.bidCount(),
                NO_WATCHERS_YET,
                a.status(),
                a.closesAt(),
                a.leaderId(),
                a.winnerBidId(),
                a.outcome(),
                a.winner(),
                a.finalPrice(),
                a.paymentStatus(),
                a.version(),
                a.createdAt());
    }
}