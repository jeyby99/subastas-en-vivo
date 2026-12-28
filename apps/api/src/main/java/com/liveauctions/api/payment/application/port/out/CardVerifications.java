package com.liveauctions.api.payment.application.port.out;

import java.util.UUID;

/** Tells the Users context that a user has a verified card. Needs the caller's transaction. */
public interface CardVerifications {

    void markCardVerified(UUID userId);
}
