package com.liveauctions.api.payment.adapter.out.stripe;

import com.liveauctions.api.payment.application.port.out.PaymentProvider;
import com.liveauctions.api.payment.domain.PaymentRequest;

/** No Stripe key configured (local default, PROD): auctions close and nobody is charged (criterion 8). */
class DisabledPaymentProvider implements PaymentProvider {

    @Override
    public boolean isEnabled() {
        return false;
    }

    @Override
    public String createPayment(PaymentRequest request) {
        throw new IllegalStateException("Payments are off: STRIPE_SECRET_KEY is not set");
    }
}
