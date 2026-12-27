package com.liveauctions.api.payment.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * One try of a user to save a card (GPW-237). It has no card until the provider's signed event
 * arrives; the verified registration that started last is the card in use.
 *
 * @param customerReference the provider's id of the user, the same in all their registrations
 * @param setupReference    the provider's id of this registration (Stripe SetupIntent)
 * @param startedAt         when the user asked for it, which decides the card in use
 */
public record CardRegistration(UUID id, UUID userId, String customerReference, String setupReference,
                               Instant startedAt) {

    /** Invariant 3: an event verifies a card only for the user who started the registration. */
    public boolean belongsTo(String customer) {
        return customerReference.equals(customer);
    }
}
