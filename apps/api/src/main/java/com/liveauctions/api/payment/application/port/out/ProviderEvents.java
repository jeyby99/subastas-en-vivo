package com.liveauctions.api.payment.application.port.out;

import java.time.Instant;

/** The provider events already received (invariant 4). Needs the caller's transaction. */
public interface ProviderEvents {

    /** Records the event id; false when it was already recorded, so the event is a duplicate. */
    boolean recordIfNew(String eventId, String type, Instant now);
}
