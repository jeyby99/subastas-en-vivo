package com.liveauctions.api.payment.application.port.in;

import java.util.UUID;

/** Charges the winner of a closed auction (GPW-133, criteria 1 and 7). */
public interface ChargeWinnerUseCase {

    /**
     * Saves the payment attempt of the auction's winning bid and asks the provider to charge it. Does
     * nothing when the auction has no winning bid to charge: it is not closed, it has no winner, or it
     * is already paid. Safe to call more than once.
     */
    void chargeWinner(UUID auctionId);

    /**
     * Sends again the attempts that never reached the provider, with the same idempotency key, and
     * charges the winners whose attempt was never saved. Returns how many reached the provider.
     */
    int retryUnsentAttempts();
}
