package com.liveauctions.api.payment.domain;

/**
 * What the browser needs to send a card to the provider, without passing through this API.
 *
 * @param reference      the provider's id of the registration
 * @param clientSecret   lets its holder complete this one registration; it is never saved or logged
 * @param publishableKey the public key of the provider's account
 */
public record CardSetup(String reference, String clientSecret, String publishableKey) {

    /** A record prints all its fields, and this one must not reach a log with its secret. */
    @Override
    public String toString() {
        return "CardSetup[reference=" + reference + "]";
    }
}
