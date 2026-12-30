package com.liveauctions.api.auction.adapter.in.web;

import com.liveauctions.api.auction.domain.AuditEvent;
import com.liveauctions.api.auction.domain.AuditReport;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** AuditTrail of the contract. The id of an event stays inside: it only keeps the trail without repeated events. */
record AuditTrailResponse(UUID auctionId, boolean complete, List<AuditEventResponse> events) {

    record AuditEventResponse(AuditEvent.Type type, Instant at, long version, Map<String, String> detail) {
    }

    static AuditTrailResponse of(AuditReport report) {
        return new AuditTrailResponse(report.auctionId(), report.complete(), report.events().stream()
                .map(event -> new AuditEventResponse(event.type(), event.at(), event.version(), event.detail()))
                .toList());
    }
}
