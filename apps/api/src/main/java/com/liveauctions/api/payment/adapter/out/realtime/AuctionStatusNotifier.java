package com.liveauctions.api.payment.adapter.out.realtime;

import com.liveauctions.api.auction.application.port.in.GetAuctionUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.payment.application.port.out.PaymentNotifications;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Sends the auction's status event (outcome and paymentStatus) to the open screens after a payment
 * changes, through the same STOMP topic as the close (/topic/auctions/{id}/status).
 */
@Component
class AuctionStatusNotifier implements PaymentNotifications {

    private static final Logger log = LoggerFactory.getLogger(AuctionStatusNotifier.class);

    private final GetAuctionUseCase auctions;
    private final AuctionEvents events;

    AuctionStatusNotifier(GetAuctionUseCase auctions, AuctionEvents events) {
        this.auctions = auctions;
        this.events = events;
    }

    @Override
    public void paymentChanged(UUID auctionId) {
        try {
            events.auctionClosed(auctions.get(auctionId));
        } catch (RuntimeException e) {
            // The payment is already saved; clients catch up with GET /api/auctions/{id}.
            log.warn("Could not publish the payment status of auction {}", auctionId, e);
        }
    }
}
