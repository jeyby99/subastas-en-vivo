package com.liveauctions.api.payment.adapter.in.web;

import com.liveauctions.api.payment.domain.CardSetup;

/** What the card form needs to send the card to Stripe (schema CardRegistration). */
record CardRegistrationResponse(String clientSecret, String publishableKey) {

    static CardRegistrationResponse from(CardSetup setup) {
        return new CardRegistrationResponse(setup.clientSecret(), setup.publishableKey());
    }

    /** Spring can log the body of an answer; the client secret must not be in it. */
    @Override
    public String toString() {
        return "CardRegistrationResponse[publishableKey=" + publishableKey + "]";
    }
}
