package com.liveauctions.api.payment.adapter.out.stripe;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.payment.application.port.out.PaymentProviderException;
import com.liveauctions.api.payment.domain.PaymentRequest;
import com.stripe.exception.ApiConnectionException;
import com.stripe.exception.ApiException;
import com.stripe.exception.AuthenticationException;
import com.stripe.exception.CardException;
import com.stripe.exception.IdempotencyException;
import com.stripe.exception.InvalidRequestException;
import com.stripe.exception.RateLimitException;
import com.stripe.exception.StripeException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * GPW-133, criterion 7: which Stripe answers are retried with the same idempotency key and which stop
 * the attempt. Built from the SDK's own exceptions; no network calls.
 */
class StripeFailureTest {

    private static final PaymentRequest REQUEST = new PaymentRequest(UUID.randomUUID(), UUID.randomUUID(), 4_250L, "usd",
            null);

    private static PaymentProviderException classify(StripeException e) {
        return StripePaymentProvider.failure(REQUEST, e);
    }

    @Test
    void failuresThatCanChangeOnTheirOwnAreRetried() {
        assertThat(classify(new ApiConnectionException("timeout")).isRetryable()).isTrue();
        assertThat(classify(new RateLimitException("slow down", null, "req_1", "rate_limit", 429, null))
                .isRetryable()).isTrue();
        assertThat(classify(new ApiException("Stripe is down", "req_2", null, 503, null)).isRetryable()).isTrue();
        assertThat(classify(new IdempotencyException("same key in progress", "req_3", "idempotency_key_in_use", 409))
                .isRetryable()).isTrue();
    }

    @Test
    void answersThatRepeatForeverStopTheAttemptAndKeepASafeReason() {
        PaymentProviderException invalid = classify(new InvalidRequestException(
                "The `payment_method_types` parameter is no longer supported", "payment_method_types", "req_4",
                "parameter_unknown", 400, null));
        PaymentProviderException conflict = classify(new IdempotencyException(
                "Keys for idempotent requests can only be used with the same parameters", "req_5", null, 400));
        PaymentProviderException wrongKey = classify(new AuthenticationException(
                "Invalid API Key provided: sk_test_****1234", "req_6", null, 401));
        PaymentProviderException declined = classify(new CardException("Your card was declined.", "req_7",
                "card_declined", null, "generic_decline", null, 402, null));

        assertThat(invalid.isRetryable()).isFalse();
        assertThat(invalid.reason()).isEqualTo("HTTP 400 parameter_unknown");
        assertThat(conflict.isRetryable()).isFalse();
        assertThat(conflict.reason()).isEqualTo("HTTP 400 IdempotencyException");
        assertThat(wrongKey.isRetryable()).isFalse();
        assertThat(wrongKey.reason()).isEqualTo("HTTP 401 AuthenticationException").doesNotContain("sk_");
        assertThat(declined.isRetryable()).isFalse();
        assertThat(declined.reason()).isEqualTo("HTTP 402 card_declined");
    }
}
