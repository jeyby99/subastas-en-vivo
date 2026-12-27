package com.liveauctions.api.payment.application.port.out;

import com.liveauctions.api.payment.domain.CardRegistration;
import com.liveauctions.api.payment.domain.SavedCard;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** The customers and card registrations: only the provider's ids. Needs the caller's transaction. */
public interface PaymentCards {

    Optional<String> findCustomer(UUID userId);

    /** The card to charge: the user's verified registration that started last. */
    Optional<SavedCard> findCardInUse(UUID userId);

    /** Saves the registration, and the user's customer if it is their first one. */
    void save(CardRegistration registration);

    /** The registration with this provider id, locked until the end of the transaction. */
    Optional<CardRegistration> lockBySetupReference(String setupReference);

    /** Gives the registration its card; false when it already had one, which does not change. */
    boolean verify(UUID registrationId, String paymentMethodReference, Instant now);
}
