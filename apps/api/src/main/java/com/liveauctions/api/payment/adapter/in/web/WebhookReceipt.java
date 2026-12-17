package com.liveauctions.api.payment.adapter.in.web;

import com.liveauctions.api.payment.application.port.in.ConfirmPaymentUseCase.Confirmation;

/** Answer to Stripe for a verified event (schema WebhookReceipt). Stripe only looks at the 200. */
record WebhookReceipt(boolean received, Confirmation result) {

    static WebhookReceipt of(Confirmation result) {
        return new WebhookReceipt(true, result);
    }
}
