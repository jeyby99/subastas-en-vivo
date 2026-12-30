package com.liveauctions.api.payment.application.port.out;

import com.liveauctions.api.payment.domain.PaymentAttempt;
import com.liveauctions.api.payment.domain.PaymentStatus;
import com.liveauctions.api.payment.domain.SavedCard;
import com.liveauctions.api.payment.domain.WinningBid;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage of payment attempts. Writes need the caller's transaction. */
public interface PaymentAttempts {

    /** The WON bid of a CLOSED auction whose outcome is still PENDING; empty for any other auction. */
    Optional<WinningBid> findWinningBid(UUID auctionId);

    /**
     * Saves attempt 1 of the bid with this card. When the bid already has attempts, it saves nothing (never two
     * first ones) and returns the last one, with its own card.
     *
     * @param card the winner's card in use, or null when they have none
     */
    PaymentAttempt saveFirstAttempt(WinningBid winningBid, String currency, SavedCard card, Instant now);

    /**
     * Saves the attempt that follows a declined one (GPW-85): the same bid, amount, currency and deadline, with
     * another card. The caller holds the lock of the auction, so two of them never start at once.
     */
    void saveNextAttempt(PaymentAttempt declined, SavedCard card, Instant now);

    /** The attempt with the highest number of an auction. */
    Optional<PaymentAttempt> findLast(UUID auctionId);

    /**
     * The closed auctions that this user won and has not paid, also with a charge in progress, always in the
     * same order, so two transactions that lock them never wait for each other.
     */
    List<UUID> findUnpaidAuctions(UUID userId);

    /**
     * Closed auctions whose last attempt was declined and whose deadline is not after this moment, the oldest
     * deadline first. An auction with a charge in progress is not one of them.
     */
    List<UUID> findEndedWindows(Instant now, int limit);

    /** Records the provider's id of an attempt that has none yet. */
    void recordProviderReference(UUID attemptId, String providerReference, Instant now);

    /** Stops retrying an attempt that the provider refused for good or that is too old, and keeps why. */
    void recordSendError(UUID attemptId, String reason, Instant now);

    /**
     * PENDING attempts with no provider id and no permanent send error, created before the given time,
     * oldest first.
     */
    List<PaymentAttempt> findUnsent(Instant createdBefore, int limit);

    /**
     * Auctions with a WON bid to charge and no attempt at all, whose closing time is in the given range,
     * oldest first: the API stopped or failed after the close and before it saved the attempt.
     */
    List<UUID> findWithoutAttempt(Instant closedAfter, Instant closedBefore, int limit);

    Optional<PaymentAttempt> findById(UUID attemptId);

    Optional<PaymentAttempt> findByProviderReference(String providerReference);

    /** Locks the attempt row until the transaction ends and reads it again. */
    Optional<PaymentAttempt> lock(UUID attemptId);

    /** Moves a PENDING attempt to its final status, with its recovery deadline (null if it was never declined). */
    void settle(UUID attemptId, PaymentStatus status, String providerReference, Instant recoveryDeadline,
                Instant now);
}
