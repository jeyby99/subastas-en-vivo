package com.liveauctions.api.payment.adapter.in.auction;

import com.liveauctions.api.auction.application.port.out.WinnerPayments;
import com.liveauctions.api.payment.application.port.in.ChargeWinnerUseCase;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

/**
 * Inbound adapter between the two contexts: the closing flow of Bidding (GPW-130) asks Payments to
 * charge the winner (GPW-133), without either knowing the other's insides.
 *
 * <p>The charge runs on its own threads, because a provider that does not answer can take more than a
 * minute and the other due auctions must still close within two seconds (GPW-84). The queue lives only
 * in memory: a charge lost in a restart is found by ChargeWinnerUseCase.retryUnsentAttempts.
 */
@Component
class ChargeWinnerOnClose implements WinnerPayments, DisposableBean {

    private static final int THREADS = 2;
    private static final System.Logger LOG = System.getLogger(ChargeWinnerOnClose.class.getName());

    private final ChargeWinnerUseCase chargeWinner;
    private final ExecutorService charges = Executors.newFixedThreadPool(THREADS,
            work -> new Thread(work, "charge-winner"));

    ChargeWinnerOnClose(ChargeWinnerUseCase chargeWinner) {
        this.chargeWinner = chargeWinner;
    }

    @Override
    public void chargeWinner(UUID auctionId) {
        charges.execute(() -> {
            try {
                chargeWinner.chargeWinner(auctionId);
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Could not charge the winner of auction " + auctionId
                        + "; the payments retry will try again", e);
            }
        });
    }

    /** Lets the charges on their way finish before the database pool closes. */
    @Override
    public void destroy() throws InterruptedException {
        charges.shutdown();
        if (!charges.awaitTermination(5, TimeUnit.SECONDS)) {
            charges.shutdownNow();
        }
    }
}
