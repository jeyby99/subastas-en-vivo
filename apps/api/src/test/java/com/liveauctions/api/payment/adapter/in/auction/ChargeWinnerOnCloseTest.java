package com.liveauctions.api.payment.adapter.in.auction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.liveauctions.api.payment.application.port.in.ChargeWinnerUseCase;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** GPW-84: closing auctions never waits for the payment provider. */
class ChargeWinnerOnCloseTest {

    @Test
    void aSlowChargeDoesNotHoldTheClosingRun() throws InterruptedException {
        CountDownLatch providerAnswers = new CountDownLatch(1);
        CountDownLatch charged = new CountDownLatch(1);
        ChargeWinnerOnClose payments = new ChargeWinnerOnClose(new ChargeWinnerUseCase() {

            @Override
            public void chargeWinner(UUID auctionId) {
                try {
                    providerAnswers.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                charged.countDown();
            }

            @Override
            public int retryUnsentAttempts() {
                return 0;
            }
        });

        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> payments.chargeWinner(UUID.randomUUID()));

        assertThat(charged.getCount()).isEqualTo(1);
        providerAnswers.countDown();
        assertThat(charged.await(2, TimeUnit.SECONDS)).isTrue();
    }
}
