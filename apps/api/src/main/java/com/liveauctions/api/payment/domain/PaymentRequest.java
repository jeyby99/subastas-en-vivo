package com.liveauctions.api.payment.domain;

import java.util.UUID;

/** What the platform asks the provider to charge. The attempt id is the idempotency key. */
public record PaymentRequest(UUID attemptId, UUID auctionId, long amountInCents, String currency) {

    /** Retrying with the same key never creates a second charge at the provider (invariant 1). */
    public String idempotencyKey() {
        return attemptId.toString();
    }
}
