package com.liveauctions.api.payment.domain;

/** A webhook notification of the payment provider whose signature was already checked. */
public sealed interface VerifiedEvent permits ProviderEvent, CardEvent {

    /** The provider's id of the event: the same event can arrive more than once. */
    String id();

    String type();
}
