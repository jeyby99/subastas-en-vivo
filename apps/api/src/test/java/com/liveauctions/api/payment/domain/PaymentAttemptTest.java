package com.liveauctions.api.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** GPW-133: the rules of one payment attempt, on the domain alone. */
class PaymentAttemptTest {

    private static PaymentAttempt attempt(PaymentStatus status, String amount) {
        return new PaymentAttempt(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1, status,
                new BigDecimal(amount), PaymentAttempt.CURRENCY, null, null, Instant.parse("2026-12-08T15:00:00Z"),
                null);
    }

    @Test
    void theAmountGoesToTheProviderInCents() {
        assertThat(attempt(PaymentStatus.PENDING, "125.50").amountInCents()).isEqualTo(12_550L);
        assertThat(attempt(PaymentStatus.PENDING, "120.00").amountInCents()).isEqualTo(12_000L);
    }

    @Test
    void theIdempotencyKeyIsTheAttemptId() {
        PaymentAttempt attempt = attempt(PaymentStatus.PENDING, "120.00");

        assertThat(attempt.toRequest().idempotencyKey()).isEqualTo(attempt.id().toString());
    }

    @Test
    void onlyAPendingPaymentMovesAndOnlyToAFinalStatus() {
        PaymentAttempt pending = attempt(PaymentStatus.PENDING, "120.00");

        assertThat(pending.canMoveTo(PaymentStatus.SUCCEEDED)).isTrue();
        assertThat(pending.canMoveTo(PaymentStatus.FAILED)).isTrue();
        assertThat(pending.canMoveTo(PaymentStatus.PENDING)).isFalse();
        assertThat(pending.canMoveTo(null)).isFalse();
        assertThat(attempt(PaymentStatus.SUCCEEDED, "120.00").canMoveTo(PaymentStatus.FAILED)).isFalse();
        assertThat(attempt(PaymentStatus.FAILED, "120.00").canMoveTo(PaymentStatus.SUCCEEDED)).isFalse();
    }

    @Test
    void anEventMustCarryTheSameAmountAndCurrency() {
        PaymentAttempt attempt = attempt(PaymentStatus.PENDING, "125.50");

        assertThat(attempt.matches(12_550L, "usd")).isTrue();
        assertThat(attempt.matches(12_550L, "USD")).isTrue();
        assertThat(attempt.matches(100L, "usd")).isFalse();
        assertThat(attempt.matches(12_550L, "eur")).isFalse();
        assertThat(attempt.matches(null, "usd")).isFalse();
    }

    @Test
    void onlyThePaymentEventsHaveAResult() {
        assertThat(new ProviderEvent("evt_1", ProviderEvent.PAYMENT_SUCCEEDED, null, null, null, null).result())
                .isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(new ProviderEvent("evt_2", ProviderEvent.PAYMENT_FAILED, null, null, null, null).result())
                .isEqualTo(PaymentStatus.FAILED);
        assertThat(new ProviderEvent("evt_3", "charge.refunded", null, null, null, null).result()).isNull();
    }
}
