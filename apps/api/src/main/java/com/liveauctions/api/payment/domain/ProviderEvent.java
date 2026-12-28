package com.liveauctions.api.payment.domain;

import java.util.UUID;

/**
 * A webhook notification of the payment provider, already verified by its signature. The fields of
 * the payment are null when the event is not about a payment.
 *
 * @param attemptId the attempt id the platform put in the payment's metadata, or null
 */
public record ProviderEvent(String id, String type, String paymentReference, UUID attemptId,
                            Long amountInCents, String currency) implements VerifiedEvent {

    public static final String PAYMENT_SUCCEEDED = "payment_intent.succeeded";
    public static final String PAYMENT_FAILED = "payment_intent.payment_failed";

    /** The status this event moves a payment to, or null when the platform does not handle the type. */
    public PaymentStatus result() {
        return switch (type) {
            case PAYMENT_SUCCEEDED -> PaymentStatus.SUCCEEDED;
            case PAYMENT_FAILED -> PaymentStatus.FAILED;
            default -> null;
        };
    }
}
