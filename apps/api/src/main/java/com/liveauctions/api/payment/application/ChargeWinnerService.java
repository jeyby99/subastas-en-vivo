package com.liveauctions.api.payment.application;

import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.payment.application.port.in.ChargeWinnerUseCase;
import com.liveauctions.api.payment.application.port.out.PaymentAlerts;
import com.liveauctions.api.payment.application.port.out.PaymentAttempts;
import com.liveauctions.api.payment.application.port.out.PaymentCards;
import com.liveauctions.api.payment.application.port.out.PaymentProvider;
import com.liveauctions.api.payment.application.port.out.PaymentProviderException;
import com.liveauctions.api.payment.domain.PaymentAttempt;
import com.liveauctions.api.payment.domain.PaymentStatus;
import com.liveauctions.api.payment.domain.SavedCard;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Charges the winner of a closed auction (GPW-133). Only the WON bid of the auction, read by the
 * server, can be charged, for its own amount: no request carries a bidder or an amount. The attempt is
 * committed before the provider is called, and the provider call runs outside any transaction and
 * any lock, so a slow provider never blocks bids.
 *
 * <p>The winner pays with their verified card (GPW-237). The attempt keeps the card it started with, so a
 * retry repeats the same request even if the winner has changed it. A bid needs a card since GPW-66, so
 * only a winner who bid before that, or where nobody can register one, pays with the shared test card.
 */
public class ChargeWinnerService implements ChargeWinnerUseCase {

    /** An unsent attempt younger than this may still be on its way: the retry leaves it alone. */
    static final Duration RETRY_AFTER = Duration.ofSeconds(30);
    /**
     * An unsent attempt older than this is not sent again. Stripe can forget an idempotency key after
     * 24 hours, so a charge it made and could not answer would be made twice. One hour of margin.
     */
    static final Duration SEND_WINDOW = Duration.ofHours(23);
    static final String TOO_OLD = "not sent within 23 h; check it in the provider before charging again";
    /**
     * How far back the retry looks for a winner without an attempt. The limit keeps the auctions that
     * closed while payments were off from being charged when an environment turns them on.
     */
    static final Duration MISSING_ATTEMPT_WINDOW = Duration.ofHours(24);
    static final int RETRY_BATCH_SIZE = 20;

    private static final System.Logger LOG = System.getLogger(ChargeWinnerService.class.getName());

    private final PaymentAttempts attempts;
    private final PaymentCards cards;
    private final PaymentProvider provider;
    private final PaymentAlerts alerts;
    private final Transactions transactions;
    private final Clock clock;

    public ChargeWinnerService(PaymentAttempts attempts, PaymentCards cards, PaymentProvider provider,
                               PaymentAlerts alerts, Transactions transactions, Clock clock) {
        this.attempts = attempts;
        this.cards = cards;
        this.provider = provider;
        this.alerts = alerts;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Override
    public void chargeWinner(UUID auctionId) {
        if (!provider.isEnabled()) {
            return; // criterion 8: no provider configured, the auction closes without a payment
        }
        charge(auctionId);
    }

    private boolean charge(UUID auctionId) {
        Optional<PaymentAttempt> attempt = transactions.inTransaction(() -> attempts.findWinningBid(auctionId)
                .map(winningBid -> {
                    SavedCard card = cards.findCardInUse(winningBid.bidderId()).orElse(null);
                    return attempts.saveFirstAttempt(winningBid, PaymentAttempt.CURRENCY, card, clock.instant());
                }));
        return attempt.filter(a -> a.status() == PaymentStatus.PENDING && !a.isSent()).map(this::send).orElse(false);
    }

    @Override
    public int retryUnsentAttempts() {
        if (!provider.isEnabled()) {
            return 0;
        }
        Instant now = clock.instant();
        Instant before = now.minus(RETRY_AFTER);
        List<PaymentAttempt> unsent = transactions.inTransaction(() -> attempts.findUnsent(before, RETRY_BATCH_SIZE));
        int sent = 0;
        for (PaymentAttempt attempt : unsent) {
            if (send(attempt)) {
                sent++;
            }
        }
        List<UUID> withoutAttempt = transactions.inTransaction(() -> attempts.findWithoutAttempt(
                now.minus(MISSING_ATTEMPT_WINDOW), before, RETRY_BATCH_SIZE));
        for (UUID auctionId : withoutAttempt) {
            LOG.log(System.Logger.Level.WARNING, "Auction " + auctionId
                    + " closed with a winner and no payment attempt; charging it now");
            if (charge(auctionId)) {
                sent++;
            }
        }
        return sent;
    }

    /**
     * The same attempt always uses the same idempotency key, so a retry never charges twice while the
     * provider remembers the key. Later than that a person has to check it.
     */
    private boolean send(PaymentAttempt attempt) {
        if (attempt.createdAt().isBefore(clock.instant().minus(SEND_WINDOW))) {
            transactions.inTransaction(() -> {
                attempts.recordSendError(attempt.id(), TOO_OLD, clock.instant());
                return null;
            });
            LOG.log(System.Logger.Level.ERROR, "Payment attempt " + attempt.id() + " stopped: " + TOO_OLD);
            alerts.chargeFailed(attempt, TOO_OLD);
            return false;
        }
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
            alerts.chargeFailed(attempt, e.reason());
            return false;
        }
        transactions.inTransaction(() -> {
            attempts.recordProviderReference(attempt.id(), providerReference, clock.instant());
            return null;
        });
        return true;
    }
}
