package com.liveauctions.api.auction.application.port.in;

import com.liveauctions.api.auction.domain.AuditReport;
import java.util.UUID;

/** The story of one auction, for the staff only: it joins people and money. */
public interface GetAuditTrailUseCase {

    /** @throws com.liveauctions.api.auction.domain.AuctionNotFoundException if the id does not exist */
    AuditReport auditTrailOf(UUID auctionId);
}
