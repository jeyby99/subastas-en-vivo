package com.liveauctions.api.payment.application.port.out;

import com.liveauctions.api.payment.domain.PaymentRequest;

/** The payment provider (Stripe in test mode, or none when it is not configured). */
public interface PaymentProvider {

    /** False when no provider is configured (local default): auctions close without payments. */
    boolean isEnabled();

    /**
     * Creates and confirms the charge, using {@link PaymentRequest#idempotencyKey()} so a retry never
     * charges twice. Stripe can forget a key after 24 hours, so the caller must not retry an older one.
     *
     * <p>A card that the bank declines is a normal answer: the payment exists at the provider, and the
     * signed event tells that it failed.
     *
     * @return the provider's id of the payment
     * @throws PaymentProviderException when the provider cannot be reached or answers with an error
     */
    String createPayment(PaymentRequest request);
}
