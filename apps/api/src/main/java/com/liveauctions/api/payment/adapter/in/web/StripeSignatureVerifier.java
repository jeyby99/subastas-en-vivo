package com.liveauctions.api.payment.adapter.in.web;

import com.liveauctions.api.payment.domain.ProviderEvent;
import com.stripe.exception.EventDataObjectDeserializationException;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.model.Event;
import com.stripe.model.PaymentIntent;
import com.stripe.model.StripeObject;
import com.stripe.net.Webhook;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Checks the Stripe-Signature header against the raw body with STRIPE_WEBHOOK_SECRET, before anything
 * reads the body (invariant 3). Stripe's SDK also rejects a timestamp older than its 5-minute
 * tolerance, so an old request cannot be replayed.
 */
@Component
class StripeSignatureVerifier {

    private final String webhookSecret;

    StripeSignatureVerifier(@Value("${app.stripe.webhook-secret}") String webhookSecret) {
        this.webhookSecret = webhookSecret;
    }

    ProviderEvent verify(String payload, String signature) {
        if (webhookSecret == null || webhookSecret.isBlank()) {
            throw new InvalidWebhookException("STRIPE_WEBHOOK_SECRET is not set: no event can be trusted", null);
        }
        if (payload == null || signature == null || signature.isBlank()) {
            throw new InvalidWebhookException("Missing body or Stripe-Signature header", null);
        }
        Event event;
        try {
            event = Webhook.constructEvent(payload, signature, webhookSecret);
        } catch (SignatureVerificationException e) {
            throw new InvalidWebhookException("The Stripe-Signature does not match the body", e);
        } catch (RuntimeException e) {
            throw new InvalidWebhookException("The body is not a Stripe event", e);
        }
        return toProviderEvent(event);
    }

    /**
     * Keeps only what the platform needs. deserializeUnsafe reads the payment even when the account's
     * Stripe API version differs from the SDK's; the fields used here exist in every version.
     */
    private static ProviderEvent toProviderEvent(Event event) {
        StripeObject object;
        try {
            object = event.getDataObjectDeserializer().deserializeUnsafe();
        } catch (EventDataObjectDeserializationException | RuntimeException e) {
            object = null;
        }
        if (!(object instanceof PaymentIntent intent)) {
            return new ProviderEvent(event.getId(), event.getType(), null, null, null, null);
        }
        Map<String, String> metadata = intent.getMetadata() == null ? Map.of() : intent.getMetadata();
        return new ProviderEvent(event.getId(), event.getType(), intent.getId(), uuid(metadata.get("attemptId")),
                intent.getAmount(), intent.getCurrency());
    }

    private static UUID uuid(String value) {
        try {
            return value == null ? null : UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null; // not one of ours
        }
    }
}
