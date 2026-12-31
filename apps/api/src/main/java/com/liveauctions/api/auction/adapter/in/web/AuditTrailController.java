package com.liveauctions.api.auction.adapter.in.web;

import com.liveauctions.api.auction.application.port.in.GetAuditTrailUseCase;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** The story of one auction (GPW-149). Only the staff gets here, as in StaffAuctionController. */
@RestController
class AuditTrailController {

    /** Empty without APP_MONGODB_URI. */
    private final Optional<GetAuditTrailUseCase> auditTrail;

    AuditTrailController(Optional<GetAuditTrailUseCase> auditTrail) {
        this.auditTrail = auditTrail;
    }

    @GetMapping("/api/admin/auctions/{id}/audit")
    AuditTrailResponse read(@PathVariable UUID id) {
        return auditTrail.map(trail -> AuditTrailResponse.of(trail.auditTrailOf(id)))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
