package com.liveauctions.api.payment.adapter.out.stripe;

import com.liveauctions.api.payment.application.port.out.CardProvider;
import com.liveauctions.api.payment.domain.CardSetup;
import com.stripe.StripeClient;
import com.stripe.exception.StripeException;
import com.stripe.model.SetupIntent;
import com.stripe.net.RequestOptions;
import com.stripe.param.CustomerCreateParams;
import com.stripe.param.SetupIntentCreateParams;
import java.util.UUID;

/**
 * Registers cards with a Stripe SetupIntent in test mode (GPW-237). The browser sends the card to
 * Stripe with the client secret; this class never sees it. The result arrives in the signed webhook.
 */
class StripeCardProvider implements CardProvider {

    private final StripeClient stripe;
    private final String publishableKey;

    StripeCardProvider(StripeClient stripe, String publishableKey) {
        this.stripe = stripe;
        this.publishableKey = publishableKey;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    /** Only the user id goes to Stripe. The key made from it gives one Customer to simultaneous requests. */
    @Override
    public String createCustomer(UUID userId) {
        CustomerCreateParams params = CustomerCreateParams.builder()
                .putMetadata("userId", userId.toString())
                .build();
        try {
            return stripe.v1().customers().create(params, idempotencyKey("customer-" + userId)).getId();
        } catch (StripeException e) {
            throw StripeFailures.of("Stripe did not create the customer of user " + userId, e);
        }
    }

    @Override
    public CardSetup startRegistration(UUID registrationId, String customerReference) {
        SetupIntentCreateParams params = SetupIntentCreateParams.builder()
                .setCustomer(customerReference)
                // The auction closes while the winner may be away: the card is saved for that charge.
                .setUsage(SetupIntentCreateParams.Usage.OFF_SESSION)
                .addAllowedPaymentMethodType(SetupIntentCreateParams.AllowedPaymentMethodType.CARD)
                .putMetadata("registrationId", registrationId.toString())
                .build();
        try {
            SetupIntent intent = stripe.v1().setupIntents().create(params, idempotencyKey(registrationId.toString()));
            return new CardSetup(intent.getId(), intent.getClientSecret(), publishableKey);
        } catch (StripeException e) {
            throw StripeFailures.of("Stripe did not start card registration " + registrationId, e);
        }
    }

    private static RequestOptions idempotencyKey(String key) {
        return RequestOptions.builder().setIdempotencyKey(key).build();
    }
}
