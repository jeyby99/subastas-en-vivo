package com.liveauctions.api.payment.application.port.in;

import com.liveauctions.api.payment.domain.ProviderEvent;

/** Applies a verified provider event to its payment and its auction (GPW-133, criteria 2, 3, 5 and 6). */
public interface ConfirmPaymentUseCase {

    Confirmation confirm(ProviderEvent event);

    /** What happened to the event. The webhook answers 200 in every case. */
    enum Confirmation {
        /** The payment and the auction changed, or the card was verified. */
        APPLIED,
        /** The event had already been applied: nothing changed. */
        DUPLICATE,
        /** Unknown payment or card, unhandled type, final payment or a different amount: nothing changed. */
        IGNORED
    }
}
