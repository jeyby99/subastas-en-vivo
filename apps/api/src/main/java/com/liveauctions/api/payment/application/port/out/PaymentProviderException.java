package com.liveauctions.api.payment.application.port.out;

/**
 * The provider did not take the charge request. A retryable failure (network, timeout, 429, 5xx) is
 * sent again later with the same idempotency key; a permanent one (invalid request, wrong key,
 * idempotency conflict) never fixes itself, so the attempt stops being retried and keeps the reason.
 */
public class PaymentProviderException extends RuntimeException {

    private final boolean retryable;
    private final String reason;

    /** A retryable failure. */
    public PaymentProviderException(String message, Throwable cause) {
        this(message, cause, true, null);
    }

    private PaymentProviderException(String message, Throwable cause, boolean retryable, String reason) {
        super(message, cause);
        this.retryable = retryable;
        this.reason = reason;
    }

    /**
     * A failure that a retry cannot fix.
     *
     * @param reason short and free of secrets, e.g. "HTTP 400 parameter_unknown"; it is stored
     */
    public static PaymentProviderException permanent(String message, String reason, Throwable cause) {
        return new PaymentProviderException(message, cause, false, reason);
    }

    public boolean isRetryable() {
        return retryable;
    }

    /** Why a permanent failure happened; null for a retryable one. */
    public String reason() {
        return reason;
    }
}
