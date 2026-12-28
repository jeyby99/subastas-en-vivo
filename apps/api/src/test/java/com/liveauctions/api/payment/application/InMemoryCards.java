package com.liveauctions.api.payment.application;

import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.payment.application.port.out.CardProvider;
import com.liveauctions.api.payment.application.port.out.CardVerifications;
import com.liveauctions.api.payment.application.port.out.PaymentCards;
import com.liveauctions.api.payment.application.port.out.PaymentProviderException;
import com.liveauctions.api.payment.application.port.out.ProviderEvents;
import com.liveauctions.api.payment.domain.CardRegistration;
import com.liveauctions.api.payment.domain.CardSetup;
import com.liveauctions.api.payment.domain.SavedCard;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** In-memory fakes of the ports of the card use cases. Writes outside a transaction fail. */
final class InMemoryCards implements PaymentCards, ProviderEvents, CardVerifications {

    final Map<UUID, String> customers = new HashMap<>();
    final List<CardRegistration> registrations = new ArrayList<>();
    /** Registration id → the card the provider verified. */
    final Map<UUID, String> verifiedCards = new HashMap<>();
    final Set<UUID> verifiedUsers = new HashSet<>();
    final Set<String> events = new HashSet<>();
    final InMemoryPayments.Tx tx;
    final Transactions transactions;

    InMemoryCards() {
        this(new InMemoryPayments.Tx());
    }

    /** Shares the transactions of another fake store, as one database does. */
    InMemoryCards(InMemoryPayments.Tx tx) {
        this.tx = tx;
        this.transactions = tx;
    }

    /** Saves a card that the provider has already verified. */
    void addVerifiedCard(UUID userId, SavedCard card, Instant startedAt) {
        CardRegistration registration = new CardRegistration(UUID.randomUUID(), userId, card.customerReference(),
                "seti_" + card.paymentMethodReference(), startedAt);
        transactions.inTransaction(() -> {
            save(registration);
            return verify(registration.id(), card.paymentMethodReference(), startedAt);
        });
    }

    @Override
    public Optional<SavedCard> findCardInUse(UUID userId) {
        requireTransaction();
        return registrations.stream()
                .filter(r -> r.userId().equals(userId) && verifiedCards.containsKey(r.id()))
                .max(Comparator.comparing(CardRegistration::startedAt))
                .map(r -> new SavedCard(r.customerReference(), verifiedCards.get(r.id())));
    }

    @Override
    public Optional<String> findCustomer(UUID userId) {
        requireTransaction();
        return Optional.ofNullable(customers.get(userId));
    }

    @Override
    public void save(CardRegistration registration) {
        requireTransaction();
        customers.putIfAbsent(registration.userId(), registration.customerReference());
        registrations.add(registration);
    }

    @Override
    public Optional<CardRegistration> lockBySetupReference(String setupReference) {
        requireTransaction();
        return registrations.stream().filter(r -> r.setupReference().equals(setupReference)).findFirst();
    }

    @Override
    public boolean verify(UUID registrationId, String paymentMethodReference, Instant now) {
        requireTransaction();
        return verifiedCards.putIfAbsent(registrationId, paymentMethodReference) == null;
    }

    @Override
    public void markCardVerified(UUID userId) {
        requireTransaction();
        verifiedUsers.add(userId);
    }

    @Override
    public boolean recordIfNew(String eventId, String type, Instant now) {
        requireTransaction();
        return events.add(eventId);
    }

    private void requireTransaction() {
        if (!tx.open) {
            throw new IllegalStateException("The store was used outside a transaction");
        }
    }

    /** The card provider simulator: it checks that nobody calls it inside a transaction. */
    static final class SimulatedCardProvider implements CardProvider {

        final List<UUID> customersCreated = new ArrayList<>();
        final List<String> registrationsStarted = new ArrayList<>();
        boolean enabled = true;
        PaymentProviderException customerFailure;
        PaymentProviderException registrationFailure;
        private final InMemoryCards store;

        SimulatedCardProvider(InMemoryCards store) {
            this.store = store;
        }

        @Override
        public boolean isEnabled() {
            return enabled;
        }

        @Override
        public String createCustomer(UUID userId) {
            requireNoTransaction();
            if (customerFailure != null) {
                throw customerFailure;
            }
            customersCreated.add(userId);
            return "cus_" + userId;
        }

        @Override
        public CardSetup startRegistration(UUID registrationId, String customerReference) {
            requireNoTransaction();
            if (registrationFailure != null) {
                throw registrationFailure;
            }
            registrationsStarted.add(customerReference);
            return new CardSetup("seti_" + registrationId, "secret_" + registrationId, "pk_test_simulated");
        }

        private void requireNoTransaction() {
            if (store.tx.open) {
                throw new AssertionError("The provider was called inside a transaction");
            }
        }
    }
}
