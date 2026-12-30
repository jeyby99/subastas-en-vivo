package com.liveauctions.api.payment.application;

import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.payment.application.port.in.ConfirmPaymentUseCase.Confirmation;
import com.liveauctions.api.payment.application.port.in.VerifyCardUseCase;
import com.liveauctions.api.payment.application.port.out.CardVerifications;
import com.liveauctions.api.payment.application.port.out.PaymentCards;
import com.liveauctions.api.payment.application.port.out.ProviderEvents;
import com.liveauctions.api.payment.domain.CardEvent;
import com.liveauctions.api.payment.domain.CardRegistration;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * Applies the provider's event that verifies a card (GPW-237). One transaction holds the event id, the
 * card and the flag of the user, so none of them exists without the others. Events can arrive in any
 * order: the card in use is decided by when each registration started, not by when its event arrived.
 */
public class VerifyCardService implements VerifyCardUseCase {

    private static final System.Logger LOG = System.getLogger(VerifyCardService.class.getName());

    private final ProviderEvents events;
    private final PaymentCards cards;
    private final CardVerifications verifications;
    private final Transactions transactions;
    private final Clock clock;

    public VerifyCardService(ProviderEvents events, PaymentCards cards, CardVerifications verifications,
                             Transactions transactions, Clock clock) {
        this.events = events;
        this.cards = cards;
        this.verifications = verifications;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Override
    public Confirmation verify(CardEvent event) {
        return transactions.inTransaction(() -> verifyInTransaction(event));
    }

    private Confirmation verifyInTransaction(CardEvent event) {
        Instant now = clock.instant();
        if (!events.recordIfNew(event.id(), event.type(), now)) {
            return Confirmation.DUPLICATE;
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
        return Confirmation.APPLIED;
    }

    private static Confirmation ignore(CardEvent event, String reason) {
        LOG.log(System.Logger.Level.WARNING,
                "Ignored provider event " + event.id() + " (" + event.type() + "): " + reason);
        return Confirmation.IGNORED;
    }
}
