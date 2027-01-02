package com.liveauctions.api.payment.application;

import com.liveauctions.api.auction.application.port.out.BidderCards;
import com.liveauctions.api.payment.application.port.out.CardProvider;
import com.liveauctions.api.payment.application.port.out.PaymentCards;
import java.util.UUID;

/**
 * A bid needs a verified card (BR-001, GPW-66). Without the two Stripe keys nobody can register one, so
 * the rule is off there: if not, nobody could bid in that environment.
 */
public class CardBeforeBid implements BidderCards {

    private final CardProvider provider;
    private final PaymentCards cards;

    public CardBeforeBid(CardProvider provider, PaymentCards cards) {
        this.provider = provider;
        this.cards = cards;
    }

    @Override
    public boolean mustRegister(UUID userId) {
        return provider.isEnabled() && cards.findCardInUse(userId).isEmpty();
    }
}
