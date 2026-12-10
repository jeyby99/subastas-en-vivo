package com.liveauctions.api.payment.application;

import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.payment.application.port.in.ChargeWinnerUseCase;
import com.liveauctions.api.payment.application.port.out.PaymentAttempts;
import com.liveauctions.api.payment.application.port.out.PaymentProvider;
import com.liveauctions.api.payment.application.port.out.PaymentProviderException;
import com.liveauctions.api.payment.domain.PaymentAttempt;
import com.liveauctions.api.payment.domain.PaymentStatus;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Charges the winner of a closed auction (GPW-133). Only the WON bid of the auction, read by the
 * server, can be charged, for its own amount: no request carries a bidder or an amount. The attempt is
 * committed before the provider is called, and the provider call runs outside any transaction and
 * any lock, so a slow provider never blocks bids.
 */
public class ChargeWinnerService implements ChargeWinnerUseCase {

    /** An unsent attempt younger than this may still be on its way: the retry leaves it alone. */
    static final Duration RETRY_AFTER = Duration.ofSeconds(30);
    static final int RETRY_BATCH_SIZE = 20;

    private static final System.Logger LOG = System.getLogger(ChargeWinnerService.class.getName());

    private final PaymentAttempts attempts;
    private final PaymentProvider provider;
    private final Transactions transactions;
    private final Clock clock;

    public ChargeWinnerService(PaymentAttempts attempts, PaymentProvider provider, Transactions transactions,
                               Clock clock) {
        this.attempts = attempts;
        this.provider = provider;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Override
    public void chargeWinner(UUID auctionId) {
        if (!provider.isEnabled()) {
            return; // criterion 8: no provider configured, the auction closes without a payment
        }
        Optional<PaymentAttempt> attempt = transactions.inTransaction(() -> attempts.findWinningBid(auctionId)
                .map(winningBid -> attempts.saveFirstAttempt(winningBid, PaymentAttempt.CURRENCY, clock.instant())));
        attempt.filter(a -> a.status() == PaymentStatus.PENDING && !a.isSent()).ifPresent(this::send);
    }

    @Override
    public int retryUnsentAttempts() {
        if (!provider.isEnabled()) {
            return 0;
        }
        List<PaymentAttempt> unsent = transactions.inTransaction(
                () -> attempts.findUnsent(clock.instant().minus(RETRY_AFTER), RETRY_BATCH_SIZE));
        int sent = 0;
        for (PaymentAttempt attempt : unsent) {
            if (send(attempt)) {
                sent++;
            }
        }
        return sent;
    }

    /** The same attempt always uses the same idempotency key, so a retry never charges twice. */
    private boolean send(PaymentAttempt attempt) {
        String providerReference;
        try {
            providerReference = provider.createPayment(attempt.toRequest());
        } catch (PaymentProviderException e) {
            if (e.isRetryable()) {
                // Stays PENDING without a provider id; retryUnsentAttempts sends it again. One line per
                // try: a provider that is down for an hour must not fill the log with stack traces.
                LOG.log(System.Logger.Level.WARNING, "Could not send payment attempt " + attempt.id()
                        + ", will retry: " + e.getMessage());
                return false;
            }
            // Stays PENDING, but a retry would get the same answer: keep the reason and stop.
            transactions.inTransaction(() -> {
                attempts.recordSendError(attempt.id(), e.reason(), clock.instant());
                return null;
            });
            LOG.log(System.Logger.Level.ERROR, "Payment attempt " + attempt.id() + " was refused for good ("
                    + e.reason() + "); it will not be retried until send_error is cleared", e);
            return false;
        }
        transactions.inTransaction(() -> {
            attempts.recordProviderReference(attempt.id(), providerReference, clock.instant());
            return null;
        });
        return true;
    }
}
