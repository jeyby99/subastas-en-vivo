package com.liveauctions.api.payment.adapter.out.monitoring;

import com.liveauctions.api.payment.application.port.out.PaymentAlerts;
import com.liveauctions.api.payment.domain.PaymentAttempt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Writes one line for each failed charge (GPW-91), in the format of the security events of GPW-127. The
 * CloudWatch alarm filters by the name of the event: changing it also changes its metric filter. The
 * line has no person, card or amount: the team finds them with the attempt.
 */
@Component
class ChargeFailedLog implements PaymentAlerts {

    private static final String EVENT = "CHARGE_FAILED";
    private static final Logger log = LoggerFactory.getLogger(ChargeFailedLog.class);

    @Override
    public void chargeFailed(PaymentAttempt attempt, String reason) {
        log.atWarn()
                .addKeyValue("event", EVENT)
                .addKeyValue("auctionId", attempt.auctionId())
                .addKeyValue("attemptId", attempt.id())
                .addKeyValue("reason", reason)
                .log("Payment event {}", EVENT);
    }
}
