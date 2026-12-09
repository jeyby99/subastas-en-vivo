package com.liveauctions.api.payment.adapter.in.scheduling;

import com.liveauctions.api.payment.application.port.in.ChargeWinnerUseCase;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Sends again the payment attempts that never reached the provider (GPW-133, criterion 7), with the
 * same idempotency key. On and off together with the closing scheduler (app.closing.enabled).
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "app.closing.enabled", havingValue = "true", matchIfMissing = true)
class PaymentRetryScheduler {

    private final ChargeWinnerUseCase chargeWinner;

    PaymentRetryScheduler(ChargeWinnerUseCase chargeWinner) {
        this.chargeWinner = chargeWinner;
    }

    @Scheduled(fixedDelayString = "${app.payments.retry-interval:15s}")
    void retryUnsentAttempts() {
        chargeWinner.retryUnsentAttempts();
    }
}
