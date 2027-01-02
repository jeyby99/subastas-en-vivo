package com.liveauctions.api.payment.application;

import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.auction.application.port.out.WinnerPayments;
import com.liveauctions.api.payment.application.port.in.ConfirmPaymentUseCase;
import com.liveauctions.api.payment.application.port.out.AuctionSettlement;
import com.liveauctions.api.payment.application.port.out.DeclineNotices;
import com.liveauctions.api.payment.application.port.out.PaymentAlerts;
import com.liveauctions.api.payment.application.port.out.PaymentAttempts;
import com.liveauctions.api.payment.application.port.out.PaymentNotifications;
import com.liveauctions.api.payment.application.port.out.ProviderEvents;
import com.liveauctions.api.payment.domain.PaymentAttempt;
import com.liveauctions.api.payment.domain.PaymentStatus;
import com.liveauctions.api.payment.domain.ProviderEvent;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Applies a verified provider event (GPW-133). Everything happens in one transaction: the event id is
 * recorded first, so a second delivery stops there; then the auction row is locked (ADR-0002) and
 * the payment and the auction move together. The status event goes out only after the commit, and so does the
 * next charge, when the card was declined and its winner already has another one (GPW-85).
 */
public class ConfirmPaymentService implements ConfirmPaymentUseCase {

    /** The code of the bank is in the line that the provider adapter writes, with the same attempt. */
    static final String DECLINED = "declined";

    private static final System.Logger LOG = System.getLogger(ConfirmPaymentService.class.getName());

    private final ProviderEvents events;
    private final PaymentAttempts attempts;
    private final AuctionSettlement settlement;
    private final PaymentRecovery recovery;
    private final WinnerPayments charges;
    private final PaymentNotifications notifications;
    private final PaymentAlerts alerts;
    private final DeclineNotices declines;
    private final Transactions transactions;
    private final Clock clock;

    public ConfirmPaymentService(ProviderEvents events, PaymentAttempts attempts, AuctionSettlement settlement,
                                 PaymentRecovery recovery, WinnerPayments charges,
                                 PaymentNotifications notifications, PaymentAlerts alerts,
                                 DeclineNotices declines, Transactions transactions, Clock clock) {
        this.events = events;
        this.attempts = attempts;
        this.settlement = settlement;
        this.recovery = recovery;
        this.charges = charges;
        this.notifications = notifications;
        this.alerts = alerts;
        this.declines = declines;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Override
    public Confirmation confirm(ProviderEvent event) {
        Outcome outcome = transactions.inTransaction(() -> confirmInTransaction(event));
        // inTransaction has returned: the change is committed before anyone hears about it.
        if (outcome.confirmation() == Confirmation.APPLIED) {
            notifications.paymentChanged(outcome.attempt().auctionId());
            if (outcome.failed()) {
                alerts.chargeFailed(outcome.attempt(), DECLINED);
            }
            if (outcome.nextCharge()) {
                charges.chargeWinner(outcome.attempt().auctionId());
            } else if (outcome.failed()) {
                declines.chargeDeclined(outcome.attempt(), outcome.deadline());
            }
        }
        return outcome.confirmation();
    }

    private Outcome confirmInTransaction(ProviderEvent event) {
        Instant now = clock.instant();
        if (!events.recordIfNew(event.id(), event.type(), now)) {
            return Outcome.of(Confirmation.DUPLICATE); // invariant 4
        }
        PaymentStatus next = event.result();
        if (next == null) {
            return ignore(event, "its type is not handled");
        }
        Optional<PaymentAttempt> found = findAttempt(event);
        if (found.isEmpty()) {
            return ignore(event, "the platform did not create this payment");
        }
        UUID auctionId = found.get().auctionId();
        settlement.lockAuction(auctionId);
        PaymentAttempt attempt = attempts.lock(found.get().id()).orElseThrow();

        if (!attempt.canMoveTo(next)) {
            return ignore(event, "payment " + attempt.id() + " is already " + attempt.status());
        }
        if (!attempt.matches(event.amountInCents(), event.currency())) {
            return ignore(event, "its amount or currency differs from payment " + attempt.id());
        }
        if (attempt.isSent() && event.paymentReference() != null
                && !attempt.providerReference().equals(event.paymentReference())) {
            return ignore(event, "it names another provider payment than " + attempt.id());
        }
        boolean succeeded = next == PaymentStatus.SUCCEEDED;
        Instant deadline = succeeded ? attempt.recoveryDeadline() : attempt.deadlineAfterDecline(now);
        attempts.settle(attempt.id(), next, event.paymentReference(), deadline, now);
        settlement.recordPayment(auctionId, succeeded);
        return new Outcome(Confirmation.APPLIED, attempt, deadline, !succeeded,
                !succeeded && recovery.startNextCharge(auctionId, now));
    }

    /** The platform's own attempt id travels in the payment's metadata; the provider id is the fallback. */
    private Optional<PaymentAttempt> findAttempt(ProviderEvent event) {
        if (event.attemptId() != null) {
            return attempts.findById(event.attemptId());
        }
        if (event.paymentReference() != null) {
            return attempts.findByProviderReference(event.paymentReference());
        }
        return Optional.empty();
    }

    private static Outcome ignore(ProviderEvent event, String reason) {
        LOG.log(System.Logger.Level.INFO, "Ignored provider event " + event.id() + " (" + event.type() + "): " + reason);
        return Outcome.of(Confirmation.IGNORED);
    }

    private record Outcome(Confirmation confirmation, PaymentAttempt attempt, Instant deadline, boolean failed,
            boolean nextCharge) {
        static Outcome of(Confirmation confirmation) {
            return new Outcome(confirmation, null, null, false, false);
        }
    }
}
