package com.liveauctions.api.payment.domain;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * One charge of a winning bid at the payment provider (GPW-133).
 *
 * @param card the winner's card when the attempt was created, or null for the shared test card. It never
 *             changes: the provider refuses a retry with the same key and another card (GPW-237)
 * @param recoveryDeadline until when the winner can pay with another card (GPW-85). The first decline sets
 *             it and the next attempts copy it; null before any decline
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
        Instant createdAt,
        Instant recoveryDeadline) {

    /** The platform charges in US dollars this sprint (Stripe test mode). */
    public static final String CURRENCY = "usd";

    /** FR-033: how long the winner has to pay after the first decline. */
    static final Duration RECOVERY_WINDOW = Duration.ofHours(24);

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

    /** The deadline when this attempt is declined now: another decline never extends it (GPW-85). */
    public Instant deadlineAfterDecline(Instant now) {
        return recoveryDeadline != null ? recoveryDeadline : now.plus(RECOVERY_WINDOW);
    }

    /** True when this attempt was declined, its window is open and the card is not the declined one (GPW-85). */
    public boolean canBeFollowedBy(SavedCard otherCard, Instant now) {
        return status == PaymentStatus.FAILED && recoveryDeadline != null && now.isBefore(recoveryDeadline)
                && !otherCard.equals(card);
    }

    /** True when this attempt was declined and the time to pay with another card is over (GPW-89). */
    public boolean windowEnded(Instant now) {
        return status == PaymentStatus.FAILED && recoveryDeadline != null && !now.isBefore(recoveryDeadline);
    }

    /** An event for another amount or currency is not about this payment (GPW-17 study). */
    public boolean matches(Long eventAmountInCents, String eventCurrency) {
        return eventAmountInCents != null && eventAmountInCents == amountInCents()
                && eventCurrency != null && eventCurrency.toLowerCase(Locale.ROOT).equals(currency);
    }
}
