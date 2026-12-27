package com.liveauctions.api.payment.adapter.out.stripe;

import com.liveauctions.api.payment.application.port.out.PaymentProvider;
import com.liveauctions.api.payment.application.port.out.PaymentProviderException;
import com.liveauctions.api.payment.domain.PaymentRequest;
import com.stripe.StripeClient;
import com.stripe.exception.StripeException;
import com.stripe.model.PaymentIntent;
import com.stripe.net.RequestOptions;
import com.stripe.param.PaymentIntentCreateParams;

/**
 * Charges the winner with a Stripe PaymentIntent in test mode (GPW-133). Every winner pays with the
 * test card pm_card_visa until the second part of GPW-237 charges their own card. The result arrives
 * later through the signed webhook, not from this call.
 */
class StripePaymentProvider implements PaymentProvider {

    /** Stripe's test card that always succeeds. */
    static final String TEST_PAYMENT_METHOD = "pm_card_visa";

    private final StripeClient stripe;

    StripePaymentProvider(StripeClient stripe) {
        this.stripe = stripe;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public String createPayment(PaymentRequest request) {
        PaymentIntentCreateParams params = PaymentIntentCreateParams.builder()
                .setAmount(request.amountInCents())
                .setCurrency(request.currency())
                .setPaymentMethod(TEST_PAYMENT_METHOD)
                .setConfirm(true)
                // Stripe chooses the methods from the Dashboard settings (payment_method_types is no longer
                // accepted). Confirmed on the server, so no method that needs a redirect to a bank page.
                .setAutomaticPaymentMethods(PaymentIntentCreateParams.AutomaticPaymentMethods.builder()
                        .setEnabled(true)
                        .setAllowRedirects(PaymentIntentCreateParams.AutomaticPaymentMethods.AllowRedirects.NEVER)
                        .build())
                .setDescription("Live Auctions: winning bid of auction " + request.auctionId())
                // The webhook finds the attempt by this id, even before the PaymentIntent id is saved.
                .putMetadata("attemptId", request.attemptId().toString())
                .putMetadata("auctionId", request.auctionId().toString())
                .build();
        RequestOptions options = RequestOptions.builder()
                .setIdempotencyKey(request.idempotencyKey())
                .build();
        try {
            PaymentIntent intent = stripe.v1().paymentIntents().create(params, options);
            return intent.getId();
        } catch (StripeException e) {
            throw failure(request, e);
        }
    }

    static PaymentProviderException failure(PaymentRequest request, StripeException e) {
        return StripeFailures.of("Stripe did not create the payment of attempt " + request.attemptId(), e);
    }
}
