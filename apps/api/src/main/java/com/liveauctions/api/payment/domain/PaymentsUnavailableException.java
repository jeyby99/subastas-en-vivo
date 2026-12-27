package com.liveauctions.api.payment.domain;

/** A card cannot be registered now: payments are off in this environment, or the provider did not answer. */
public class PaymentsUnavailableException extends RuntimeException {

    public PaymentsUnavailableException() {
        super("Card registration is not available now. Try again later.");
    }
}
