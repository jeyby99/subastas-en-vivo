package com.liveauctions.api.payment.domain;

/**
 * The provider verified a card (GPW-237). It carries only the provider's ids, never card data.
 *
 * @param setupReference         the provider's id of the card registration (Stripe SetupIntent)
 * @param customerReference      the customer the card was saved for, or null
 * @param paymentMethodReference the provider's id of the card, or null
 */
public record CardEvent(String id, String type, String setupReference, String customerReference,
                        String paymentMethodReference) implements VerifiedEvent {

    public static final String CARD_VERIFIED = "setup_intent.succeeded";
}
