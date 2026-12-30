package com.liveauctions.api.payment.application;

import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.auction.application.port.out.WinnerPayments;
import com.liveauctions.api.payment.application.port.in.ConfirmPaymentUseCase.Confirmation;
import com.liveauctions.api.payment.application.port.in.VerifyCardUseCase;
import com.liveauctions.api.payment.application.port.out.AuctionSettlement;
import com.liveauctions.api.payment.application.port.out.CardVerifications;
import com.liveauctions.api.payment.application.port.out.PaymentAttempts;
import com.liveauctions.api.payment.application.port.out.PaymentCards;
import com.liveauctions.api.payment.application.port.out.PaymentNotifications;
import com.liveauctions.api.payment.application.port.out.ProviderEvents;
import com.liveauctions.api.payment.domain.CardEvent;
import com.liveauctions.api.payment.domain.CardRegistration;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Applies the provider's event that verifies a card (GPW-237). One transaction holds the event id, the
 * card and the flag of the user, so none of them exists without the others. Events can arrive in any
 * order: the card in use is decided by when each registration started, not by when its event arrived.
 *
 * <p>The same transaction starts the next charge of each declined purchase of the user (GPW-85). If the API stops
 * before it sends them, {@link ChargeWinnerService#retryUnsentAttempts} finds them.
 */
public class VerifyCardService implements VerifyCardUseCase {

    private static final System.Logger LOG = System.getLogger(VerifyCardService.class.getName());

    private final ProviderEvents events;
    private final PaymentCards cards;
    private final CardVerifications verifications;
    private final PaymentAttempts attempts;
    private final AuctionSettlement settlement;
    private final PaymentRecovery recovery;
    private final WinnerPayments charges;
    private final PaymentNotifications notifications;
    private final Transactions transactions;
    private final Clock clock;

    public VerifyCardService(ProviderEvents events, PaymentCards cards, CardVerifications verifications,
                             PaymentAttempts attempts, AuctionSettlement settlement, PaymentRecovery recovery,
                             WinnerPayments charges, PaymentNotifications notifications,
                             Transactions transactions, Clock clock) {
        this.events = events;
        this.cards = cards;
        this.verifications = verifications;
        this.attempts = attempts;
        this.settlement = settlement;
        this.recovery = recovery;
        this.charges = charges;
        this.notifications = notifications;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Override
    public Confirmation verify(CardEvent event) {
        Outcome outcome = transactions.inTransaction(() -> verifyInTransaction(event));
        // The new attempts are committed: the screens can hear about them and the provider can get them.
        for (UUID auctionId : outcome.nextCharges()) {
            notifications.paymentChanged(auctionId);
            charges.chargeWinner(auctionId);
        }
        return outcome.confirmation();
    }

    private Outcome verifyInTransaction(CardEvent event) {
        Instant now = clock.instant();
        if (!events.recordIfNew(event.id(), event.type(), now)) {
            return new Outcome(Confirmation.DUPLICATE, List.of());
        }
        Optional<CardRegistration> found = cards.lockBySetupReference(event.setupReference());
        if (found.isEmpty()) {
            return ignore(event, "the platform did not start this registration");
        }
        CardRegistration registration = found.get();
        if (!registration.belongsTo(event.customerReference())) {
            return ignore(event, "its customer is not the one of registration " + registration.id());
        }
        if (event.paymentMethodReference() == null) {
            return ignore(event, "it names no card for registration " + registration.id());
        }
        if (!cards.verify(registration.id(), event.paymentMethodReference(), now)) {
            return ignore(event, "registration " + registration.id() + " already has its card");
        }
        verifications.markCardVerified(registration.userId());
        return new Outcome(Confirmation.APPLIED, startNextCharges(registration.userId(), now));
    }

    /** Also locks the purchases with a charge in progress: its decline may be waiting to see this card. */
    private List<UUID> startNextCharges(UUID userId, Instant now) {
        List<UUID> started = new ArrayList<>();
        for (UUID auctionId : attempts.findUnpaidAuctions(userId)) {
            settlement.lockAuction(auctionId);
            if (recovery.startNextCharge(auctionId, now)) {
                settlement.recordPayment(auctionId, false);
                started.add(auctionId);
            }
        }
        return started;
    }

    private static Outcome ignore(CardEvent event, String reason) {
        LOG.log(System.Logger.Level.WARNING,
                "Ignored provider event " + event.id() + " (" + event.type() + "): " + reason);
        return new Outcome(Confirmation.IGNORED, List.of());
    }

    private record Outcome(Confirmation confirmation, List<UUID> nextCharges) {
    }
}
