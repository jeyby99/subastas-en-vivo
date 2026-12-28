package com.liveauctions.api.payment.domain;

import java.util.Objects;

/**
 * A verified card, by the provider's ids: the customer it belongs to and the card itself (GPW-237).
 * One without the other cannot be charged, so both are required.
 */
public record SavedCard(String customerReference, String paymentMethodReference) {

    public SavedCard {
        Objects.requireNonNull(customerReference, "customerReference");
        Objects.requireNonNull(paymentMethodReference, "paymentMethodReference");
    }
}
