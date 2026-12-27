package com.liveauctions.api.payment.application.port.in;

import com.liveauctions.api.payment.domain.CardSetup;
import java.util.UUID;

/** Starts the registration of a card for a signed-in user (GPW-237, criteria 1 and 9). */
public interface RegisterCardUseCase {

    /**
     * @throws com.liveauctions.api.payment.domain.PaymentsUnavailableException payments are off, or the
     *         provider did not answer; nothing was saved
     */
    CardSetup start(UUID userId);
}
