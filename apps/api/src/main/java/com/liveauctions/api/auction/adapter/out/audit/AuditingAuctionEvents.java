package com.liveauctions.api.auction.adapter.out.audit;

import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.auction.application.port.out.AuditTrail;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionOutcome;
import com.liveauctions.api.auction.domain.AuditEvent;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.RejectedBid;
import com.liveauctions.api.shared.mongodb.ConditionalOnMongoDb;
import java.time.Clock;
import org.springframework.stereotype.Component;

/** Writes the auction side of the audit trail. The payment module writes its own (PaymentAudit). */
@Component
@ConditionalOnMongoDb
class AuditingAuctionEvents implements AuctionEvents {

    private final AuditTrail trail;
    private final Clock clock;

    AuditingAuctionEvents(AuditTrail trail, Clock clock) {
        this.trail = trail;
        this.clock = clock;
    }

    @Override
    public void auctionPublished(Auction auction) {
        trail.add(AuditEvent.published(auction));
    }

    @Override
    public void bidAccepted(Auction auction, Bid bid) {
        trail.add(AuditEvent.bidAccepted(auction, bid));
    }

    @Override
    public void bidRejected(RejectedBid bid) {
        trail.add(AuditEvent.bidRejected(bid));
    }

    /** Also after each change of the payment (AuctionStatusNotifier): that is when most sales are decided. */
    @Override
    public void auctionClosed(Auction auction) {
        trail.add(AuditEvent.closed(auction));
        if (auction.outcome() != AuctionOutcome.PENDING) {
            trail.add(AuditEvent.saleDecided(auction, clock.instant()));
        }
    }
}
