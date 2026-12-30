package com.liveauctions.api.payment.adapter.out.realtime;

import com.liveauctions.api.auction.application.port.in.CurrentAuctionUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.payment.application.port.out.PaymentNotifications;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Sends the auction's status event (outcome and paymentStatus) to the open screens after a payment
 * changes, through the same STOMP topic as the close (/topic/auctions/{id}/status). It reads the command
 * side, because the payment was committed a moment ago (GPW-227, decision 4).
 */
@Component
class AuctionStatusNotifier implements PaymentNotifications {

    private static final Logger log = LoggerFactory.getLogger(AuctionStatusNotifier.class);

    private final CurrentAuctionUseCase auctions;
    private final AuctionEvents events;

    AuctionStatusNotifier(CurrentAuctionUseCase auctions, AuctionEvents events) {
        this.auctions = auctions;
        this.events = events;
    }

    @Override
    public void paymentChanged(UUID auctionId) {
        try {
            events.auctionClosed(auctions.current(auctionId));
        } catch (RuntimeException e) {
            // The payment is already saved; clients catch up with GET /api/auctions/{id}.
            log.warn("Could not publish the payment status of auction {}", auctionId, e);
        }
    }
}
