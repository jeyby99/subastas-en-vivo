package com.liveauctions.api.payment.adapter.out.stripe;

import com.liveauctions.api.payment.application.port.out.CardProvider;
import com.liveauctions.api.payment.domain.CardSetup;
import java.util.UUID;

/** One of the two Stripe keys is missing (local default, PROD): no card can be registered (GPW-237). */
class DisabledCardProvider implements CardProvider {

    @Override
    public boolean isEnabled() {
        return false;
    }

    @Override
    public String createCustomer(UUID userId) {
        throw off();
    }

    @Override
    public CardSetup startRegistration(UUID registrationId, String customerReference) {
        throw off();
    }

    private static IllegalStateException off() {
        return new IllegalStateException(
                "Card registration is off: STRIPE_SECRET_KEY or STRIPE_PUBLISHABLE_KEY is not set");
    }
}
