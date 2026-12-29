package com.liveauctions.api.auction.application.port.out;

import com.liveauctions.api.auction.domain.AuditEvent;
import java.util.List;
import java.util.UUID;

/**
 * The story of each auction (GPW-149). It is a copy: PostgreSQL has the record that counts, so an event can be
 * lost, and nothing waits for it.
 */
public interface AuditTrail {

    /** Must be called after the commit. It returns at once and never throws. */
    void add(AuditEvent event);

    /** The events of an auction, in the order in which they happened. It throws if the trail does not answer. */
    List<AuditEvent> read(UUID auctionId);
}
