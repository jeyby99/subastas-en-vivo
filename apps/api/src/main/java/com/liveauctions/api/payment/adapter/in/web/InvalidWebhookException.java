package com.liveauctions.api.payment.adapter.in.web;

/** The request does not prove it comes from Stripe: no, wrong or expired signature (criterion 4). */
class InvalidWebhookException extends RuntimeException {

    InvalidWebhookException(String message, Throwable cause) {
        super(message, cause);
    }
}
