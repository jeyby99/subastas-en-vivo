package com.liveauctions.api.payment.application;

import com.liveauctions.api.payment.application.port.out.PaymentAttempts;
import com.liveauctions.api.payment.application.port.out.PaymentCards;
import java.time.Instant;
import java.util.UUID;

/**
 * Charges a declined purchase on another card of its winner (GPW-85). It is asked after a decline, because the
 * card may have changed during that charge, and after each new card.
 */
public class PaymentRecovery {

    private final PaymentAttempts attempts;
    private final PaymentCards cards;

    public PaymentRecovery(PaymentAttempts attempts, PaymentCards cards) {
        this.attempts = attempts;
        this.cards = cards;
    }

    /**
     * Saves the next attempt; true when there is one to send after the commit. The caller holds the lock of the
     * auction: with it, a decline and a new card at the same time cannot both miss the other, or both charge.
     */
    boolean startNextCharge(UUID auctionId, Instant now) {
        return attempts.findWinningBid(auctionId)
                .flatMap(bid -> cards.findCardInUse(bid.bidderId()))
                .flatMap(card -> attempts.findLast(auctionId)
                        .filter(last -> last.canBeFollowedBy(card, now))
                        .map(declined -> {
                            attempts.saveNextAttempt(declined, card, now);
                            return true;
                        }))
                .orElse(false);
    }
}
