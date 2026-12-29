package com.liveauctions.api.payment.adapter.out.audit;

import com.liveauctions.api.auction.application.port.in.CurrentAuctionUseCase;
import com.liveauctions.api.auction.application.port.out.AuditTrail;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuditEvent;
import com.liveauctions.api.payment.application.port.out.PaymentHistory;
import com.liveauctions.api.payment.application.port.out.PaymentNotifications;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/**
 * Writes the payment side of the audit trail (GPW-149). It reads the attempts here and not in the thread of the
 * trail, because later two quick changes would look like one. It adds all of them: one call can bring a declined
 * attempt and the next one (GPW-85), and the trail keeps each step once.
 */
@Component
@ConditionalOnExpression("!environment.getProperty('app.mongodb.uri', '').isBlank()")
class PaymentAudit implements PaymentNotifications {

    private static final Logger log = LoggerFactory.getLogger(PaymentAudit.class);

    private final CurrentAuctionUseCase auctions;
    private final PaymentHistory history;
    private final AuditTrail trail;

    PaymentAudit(CurrentAuctionUseCase auctions, PaymentHistory history, AuditTrail trail) {
        this.auctions = auctions;
        this.history = history;
        this.trail = trail;
    }

    @Override
    public void paymentChanged(UUID auctionId) {
        try {
            Auction auction = auctions.current(auctionId);
            history.of(auctionId).forEach(step -> trail.add(AuditEvent.paymentChanged(auction, step)));
        } catch (RuntimeException e) {
            log.warn("The audit trail does not have the payment of auction {}", auctionId, e);
        }
    }
}
