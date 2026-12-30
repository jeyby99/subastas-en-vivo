package com.liveauctions.api.payment.adapter.in.scheduling;

import com.liveauctions.api.payment.application.port.in.ChargeWinnerUseCase;
import com.liveauctions.api.payment.application.port.in.EndRecoveryUseCase;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Sends again the payment attempts that never reached the provider (GPW-133, criterion 7), with the
 * same idempotency key, and ends the 24 hours of the declined ones (GPW-89). On and off together with the closing scheduler (app.closing.enabled).
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "app.closing.enabled", havingValue = "true", matchIfMissing = true)
class PaymentRetryScheduler {

    private final ChargeWinnerUseCase chargeWinner;
    private final EndRecoveryUseCase endRecovery;

    PaymentRetryScheduler(ChargeWinnerUseCase chargeWinner, EndRecoveryUseCase endRecovery) {
        this.chargeWinner = chargeWinner;
        this.endRecovery = endRecovery;
    }

    @Scheduled(fixedDelayString = "${app.payments.retry-interval:15s}")
    void retryUnsentAttempts() {
        chargeWinner.retryUnsentAttempts();
    }

    @Scheduled(fixedDelayString = "${app.payments.retry-interval:15s}")
    void closeUnpaidAuctions() {
        endRecovery.closeUnpaidAuctions();
    }
}
