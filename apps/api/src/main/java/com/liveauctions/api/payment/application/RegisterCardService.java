package com.liveauctions.api.payment.application;

import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.payment.application.port.in.RegisterCardUseCase;
import com.liveauctions.api.payment.application.port.out.CardProvider;
import com.liveauctions.api.payment.application.port.out.PaymentCards;
import com.liveauctions.api.payment.application.port.out.PaymentProviderException;
import com.liveauctions.api.payment.domain.CardRegistration;
import com.liveauctions.api.payment.domain.CardSetup;
import com.liveauctions.api.payment.domain.PaymentsUnavailableException;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Starts a card registration (GPW-237). The provider is called outside any transaction, and what it
 * answered is saved before this method returns. The browser cannot use the client secret until then, so
 * no event can arrive for a registration that is not in the database.
 */
public class RegisterCardService implements RegisterCardUseCase {

    private static final System.Logger LOG = System.getLogger(RegisterCardService.class.getName());

    private final CardProvider provider;
    private final PaymentCards cards;
    private final Transactions transactions;
    private final Clock clock;

    public RegisterCardService(CardProvider provider, PaymentCards cards, Transactions transactions, Clock clock) {
        this.provider = provider;
        this.cards = cards;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Override
    public CardSetup start(UUID userId) {
        if (!provider.isEnabled()) {
            throw new PaymentsUnavailableException();
        }
        Instant startedAt = clock.instant();
        UUID registrationId = UUID.randomUUID();
        String customer = transactions.inTransaction(() -> cards.findCustomer(userId)).orElse(null);
        CardSetup setup;
        try {
            if (customer == null) {
                customer = provider.createCustomer(userId);
            }
            setup = provider.startRegistration(registrationId, customer);
        } catch (PaymentProviderException e) {
            throw unavailable(userId, e);
        }
        CardRegistration registration =
                new CardRegistration(registrationId, userId, customer, setup.reference(), startedAt);
        transactions.inTransaction(() -> {
            cards.save(registration);
            return null;
        });
        return setup;
    }

    /** A permanent failure (a wrong key, an invalid request) needs somebody to fix it, so it is an error. */
    private static PaymentsUnavailableException unavailable(UUID userId, PaymentProviderException e) {
        LOG.log(e.isRetryable() ? System.Logger.Level.WARNING : System.Logger.Level.ERROR,
                "Could not start a card registration for user " + userId + ": " + e.getMessage()
                        + (e.reason() == null ? "" : ", " + e.reason()));
        return new PaymentsUnavailableException();
    }
}
