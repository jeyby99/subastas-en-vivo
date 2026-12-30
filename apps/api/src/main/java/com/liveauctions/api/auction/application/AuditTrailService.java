package com.liveauctions.api.auction.application;

import com.liveauctions.api.auction.application.port.in.GetAuditTrailUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.application.port.out.AuditTrail;
import com.liveauctions.api.auction.application.port.out.PaymentHistory;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionNotFoundException;
import com.liveauctions.api.auction.domain.AuditReport;
import com.liveauctions.api.payment.domain.PaymentStep;
import java.util.List;
import java.util.UUID;

/** Reads the trail and compares it with the primary database, because the replica can be behind (GPW-149). */
public class AuditTrailService implements GetAuditTrailUseCase {

    private final AuctionRepository auctions;
    private final PaymentHistory payments;
    private final AuditTrail trail;

    public AuditTrailService(AuctionRepository auctions, PaymentHistory payments, AuditTrail trail) {
        this.auctions = auctions;
        this.payments = payments;
        this.trail = trail;
    }

    @Override
    public AuditReport auditTrailOf(UUID auctionId) {
        Auction auction = auctions.findById(auctionId).orElseThrow(() -> new AuctionNotFoundException(auctionId));
        List<PaymentStep> payment = payments.of(auctionId);
        return AuditReport.of(auction, payment, trail.read(auctionId));
    }
}
