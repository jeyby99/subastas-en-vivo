package com.liveauctions.api.payment.application.port.out;

import com.liveauctions.api.payment.domain.PaymentAttempt;

/** Tells the team that a charge failed and nobody will repeat it on its own (GPW-91). Called after the commit. */
public interface PaymentAlerts {

    /** @param reason short and free of personal data and secrets */
    void chargeFailed(PaymentAttempt attempt, String reason);
}
