package com.liveauctions.api.payment.adapter.out.stripe;

import com.liveauctions.api.payment.application.port.out.PaymentProvider;
import com.liveauctions.api.payment.application.port.out.PaymentProviderException;
import com.liveauctions.api.payment.domain.PaymentRequest;
import com.liveauctions.api.payment.domain.SavedCard;
import com.stripe.StripeClient;
import com.stripe.exception.CardException;
import com.stripe.exception.StripeException;
import com.stripe.model.PaymentIntent;
import com.stripe.net.RequestOptions;
import com.stripe.param.PaymentIntentCreateParams;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Charges the winner with a Stripe PaymentIntent in test mode (GPW-133), on their verified card or, if
 * they have none, on the shared test card (GPW-237). The result arrives later through the signed
 * webhook, not from this call.
 */
class StripePaymentProvider implements PaymentProvider {

    /** Stripe's test card that always succeeds, for a winner who bid before a card was needed (GPW-66). */
    static final String TEST_PAYMENT_METHOD = "pm_card_visa";

    private static final Logger log = LoggerFactory.getLogger(StripePaymentProvider.class);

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
        PaymentIntentCreateParams.Builder params = PaymentIntentCreateParams.builder()
                .setAmount(request.amountInCents())
                .setCurrency(request.currency())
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
                .putMetadata("auctionId", request.auctionId().toString());
        SavedCard card = request.card();
        if (card == null) {
            // Add nothing else here: attempts waiting for a retry already sent exactly these fields.
            params.setPaymentMethod(TEST_PAYMENT_METHOD);
        } else {
            // The winner is not on the page when the auction closes, so nobody can confirm a payment.
            params.setCustomer(card.customerReference())
                    .setPaymentMethod(card.paymentMethodReference())
                    .setOffSession(true);
        }
        RequestOptions options = RequestOptions.builder()
                .setIdempotencyKey(request.idempotencyKey())
                .build();
        try {
            PaymentIntent intent = stripe.v1().paymentIntents().create(params.build(), options);
            return intent.getId();
        } catch (CardException e) {
            return declined(request, e);
        } catch (StripeException e) {
            throw failure(request, e);
        }
    }

    /**
     * The bank said no (HTTP 402). Stripe created the payment and also sends payment_intent.payment_failed,
     * which moves the attempt to FAILED; here only its id is needed.
     */
    private static String declined(PaymentRequest request, CardException e) {
        PaymentIntent intent = e.getStripeError() == null ? null : e.getStripeError().getPaymentIntent();
        if (intent == null || intent.getId() == null) {
            throw failure(request, e);
        }
        log.info("Stripe declined the card of payment attempt {} ({})", request.attemptId(), e.getCode());
        return intent.getId();
    }

    static PaymentProviderException failure(PaymentRequest request, StripeException e) {
        return StripeFailures.of("Stripe did not create the payment of attempt " + request.attemptId(), e);
    }
}
