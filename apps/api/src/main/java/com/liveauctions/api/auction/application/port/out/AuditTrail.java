package com.liveauctions.api.auction.application.port.out;

import com.liveauctions.api.auction.domain.AuditEvent;

/**
 * The story of each auction (GPW-149). It is a copy: PostgreSQL has the record that counts, so an event can be
 * lost, and nothing waits for it.
 */
public interface AuditTrail {

    /** Must be called after the commit. It returns at once and never throws. */
    void add(AuditEvent event);
}
