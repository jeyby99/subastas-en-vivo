package com.liveauctions.api.payment.adapter.out.stripe;

import com.liveauctions.api.payment.application.port.out.PaymentProviderException;
import com.stripe.exception.ApiConnectionException;
import com.stripe.exception.StripeException;

/** Turns the exceptions of Stripe's SDK into the one of the port, without Stripe's own message. */
final class StripeFailures {

    private StripeFailures() {
    }

    /**
     * Only what can change on its own is retryable: no answer, 409 (the same key still in progress), 429
     * and 5xx. Any other answer (400, 401, 402, 403, 404, an idempotency key used with other
     * parameters) repeats forever with the same request.
     *
     * @param what what Stripe did not do, e.g. "Stripe did not create the payment of attempt 1"
     */
    static PaymentProviderException of(String what, StripeException e) {
        Integer status = e.getStatusCode();
        String message = what + " (HTTP " + status + ")";
        boolean retryable = e instanceof ApiConnectionException || status == null || status == 409 || status == 429
                || status >= 500;
        if (retryable) {
            return new PaymentProviderException(message, e);
        }
        // The code (e.g. parameter_unknown) or the exception type, never Stripe's message: it may echo the key.
        String code = e.getCode() != null ? e.getCode() : e.getClass().getSimpleName();
        return PaymentProviderException.permanent(message, "HTTP " + status + " " + code, e);
    }
}
