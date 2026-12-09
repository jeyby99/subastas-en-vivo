package com.liveauctions.api.payment.application.port.out;

/** The provider did not take the charge request (timeout, 5xx); the attempt is retried later. */
public class PaymentProviderException extends RuntimeException {

    public PaymentProviderException(String message, Throwable cause) {
        super(message, cause);
    }
}
