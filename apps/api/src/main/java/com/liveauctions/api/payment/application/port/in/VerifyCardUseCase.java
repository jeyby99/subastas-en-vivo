package com.liveauctions.api.payment.application.port.in;

import com.liveauctions.api.payment.application.port.in.ConfirmPaymentUseCase.Confirmation;
import com.liveauctions.api.payment.domain.CardEvent;

/** Saves the card that the provider verified and marks its user as verified (GPW-237, criteria 2, 4 and 5). */
public interface VerifyCardUseCase {

    Confirmation verify(CardEvent event);
}
