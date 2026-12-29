package com.liveauctions.api.payment.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * One charge of a winning bid at the payment provider (GPW-133).
 *
 * @param card the winner's card when the attempt was created, or null for the shared test card. It never
 *             changes: the provider refuses a retry with the same key and another card (GPW-237)
 */
public record PaymentAttempt(
        UUID id,
        UUID auctionId,
        UUID bidId,
        int attemptNumber,
        PaymentStatus status,
        BigDecimal amount,
        String currency,
        SavedCard card,
        String providerReference,
        Instant createdAt) {

    /** The platform charges in US dollars this sprint (Stripe test mode). */
    public static final String CURRENCY = "usd";

    /** Providers take the smallest unit of the currency: 125.50 USD is 12550 cents. */
    public long amountInCents() {
        return amount.movePointRight(2).longValueExact();
    }

    /** True once the provider has answered with its own id for this payment. */
    public boolean isSent() {
        return providerReference != null;
    }

    public PaymentRequest toRequest() {
        return new PaymentRequest(id, auctionId, amountInCents(), currency, card);
    }

    /**
     * Only PENDING may move, and only to a final status (invariant 5). Anything else is a late or
     * repeated event and must change nothing.
     */
    public boolean canMoveTo(PaymentStatus next) {
        return status == PaymentStatus.PENDING && next != null && next.isFinal();
    }

    /** An event for another amount or currency is not about this payment (GPW-17 study). */
    public boolean matches(Long eventAmountInCents, String eventCurrency) {
        return eventAmountInCents != null && eventAmountInCents == amountInCents()
                && eventCurrency != null && eventCurrency.toLowerCase(Locale.ROOT).equals(currency);
    }
}
