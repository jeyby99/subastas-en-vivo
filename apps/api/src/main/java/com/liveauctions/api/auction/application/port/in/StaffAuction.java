package com.liveauctions.api.auction.application.port.in;

import com.liveauctions.api.auction.domain.AuctionOutcome;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.payment.domain.PaymentStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One auction as the staff reads it. It is the only view with e-mails (GPW-146): never log it, and never
 * give it to a public route. The winner is null without one, and the payment is null without a charge.
 */
public record StaffAuction(
        UUID id,
        String title,
        AuctionStatus status,
        AuctionOutcome outcome,
        BigDecimal currentPrice,
        int bidCount,
        Instant closesAt,
        String sellerName,
        String sellerEmail,
        String winnerName,
        String winnerEmail,
        PaymentStatus paymentStatus) {
}
