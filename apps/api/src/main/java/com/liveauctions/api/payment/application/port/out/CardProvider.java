package com.liveauctions.api.payment.application.port.out;

import com.liveauctions.api.payment.domain.CardSetup;
import java.util.UUID;

/**
 * Saves cards outside the platform (GPW-237). Both calls throw {@link PaymentProviderException} when
 * the provider does not take them, and must run outside a database transaction.
 */
public interface CardProvider {

    /** False when this environment has no keys for it. */
    boolean isEnabled();

    /**
     * Creates the provider's customer for the user, with no personal data. Two calls for the same user
     * give the same customer.
     */
    String createCustomer(UUID userId);

    /** Starts a registration that only the browser, with the client secret, can complete. */
    CardSetup startRegistration(UUID registrationId, String customerReference);
}
