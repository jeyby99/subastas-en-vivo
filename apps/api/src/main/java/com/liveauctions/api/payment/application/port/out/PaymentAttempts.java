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
     * Saves attempt 1 of the bid, or returns the one that already exists (never two), with its own card.
     *
     * @param card the winner's card in use, or null when they have none
     */
    PaymentAttempt saveFirstAttempt(WinningBid winningBid, String currency, SavedCard card, Instant now);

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

    /** Moves a PENDING attempt to its final status. */
    void settle(UUID attemptId, PaymentStatus status, String providerReference, Instant now);
}
