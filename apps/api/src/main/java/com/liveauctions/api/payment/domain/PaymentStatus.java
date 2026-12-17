package com.liveauctions.api.payment.domain;

/** Status of one payment attempt: PENDING until the provider confirms it, then final. */
public enum PaymentStatus {
    PENDING,
    SUCCEEDED,
    FAILED;

    public boolean isFinal() {
        return this != PENDING;
    }
}
