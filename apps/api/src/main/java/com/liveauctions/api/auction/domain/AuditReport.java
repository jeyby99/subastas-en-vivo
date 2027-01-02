package com.liveauctions.api.auction.domain;

import com.liveauctions.api.payment.domain.PaymentStep;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The audit trail of an auction (GPW-149).
 *
 * @param complete whether it has every moment that PostgreSQL knows. It says nothing about rejected bids
 */
public record AuditReport(UUID auctionId, boolean complete, List<AuditEvent> events) {

    /** The auction and its payment must be read before the events, or a new bid would look like a lost one. */
    public static AuditReport of(Auction auction, List<PaymentStep> payment, List<AuditEvent> events) {
        Set<String> found = new HashSet<>(events.stream().map(AuditEvent::id).toList());
        long bids = events.stream().filter(event -> event.type() == AuditEvent.Type.BID_ACCEPTED).count();
        boolean complete = bids >= auction.bidCount() && found.containsAll(expected(auction, payment));
        return new AuditReport(auction.id(), complete, List.copyOf(events));
    }

    /** The bids are only counted: their ids would need one more query. */
    private static List<String> expected(Auction auction, List<PaymentStep> payment) {
        List<AuditEvent> expected = new ArrayList<>();
        expected.add(AuditEvent.published(auction));
        if (auction.status() == AuctionStatus.CLOSED) {
            expected.add(AuditEvent.closed(auction));
        }
        if (auction.outcome() != AuctionOutcome.PENDING) {
            expected.add(AuditEvent.saleDecided(auction, auction.closesAt()));
        }
        payment.stream().filter(step -> step.status().isFinal())
                .forEach(step -> expected.add(AuditEvent.paymentChanged(auction, step)));
        return expected.stream().map(AuditEvent::id).toList();
    }
}
