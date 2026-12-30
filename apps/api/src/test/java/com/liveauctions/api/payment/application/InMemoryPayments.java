package com.liveauctions.api.payment.application;

import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.payment.application.port.out.AuctionSettlement;
import com.liveauctions.api.payment.application.port.out.PaymentAlerts;
import com.liveauctions.api.payment.application.port.out.PaymentAttempts;
import com.liveauctions.api.payment.application.port.out.PaymentNotifications;
import com.liveauctions.api.payment.application.port.out.PaymentProvider;
import com.liveauctions.api.payment.application.port.out.PaymentProviderException;
import com.liveauctions.api.payment.application.port.out.ProviderEvents;
import com.liveauctions.api.payment.domain.PaymentAttempt;
import com.liveauctions.api.payment.domain.PaymentRequest;
import com.liveauctions.api.payment.domain.PaymentStatus;
import com.liveauctions.api.payment.domain.SavedCard;
import com.liveauctions.api.payment.domain.WinningBid;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * In-memory fakes of every Payments port, for the use-case tests. The store plays the database: the
 * winning bids it knows are the only ones the server may charge.
 */
final class InMemoryPayments implements PaymentAttempts, ProviderEvents, AuctionSettlement {

    /** Auction id → its WON bid; auctions not here are open, without a winner, or already paid. */
    final Map<UUID, WinningBid> winningBids = new HashMap<>();
    /** Auction id → its closing time, for the auctions that closed with a winner. */
    final Map<UUID, Instant> closedAt = new HashMap<>();
    final Map<UUID, PaymentAttempt> attempts = new LinkedHashMap<>();
    final Set<String> events = new HashSet<>();
    final Map<UUID, Long> auctionVersions = new HashMap<>();
    final Set<UUID> soldAuctions = new HashSet<>();
    final Set<UUID> unsoldAuctions = new HashSet<>();
    final List<UUID> lockedAuctions = new ArrayList<>();
    /** Attempt id → reason, for attempts the provider refused for good. */
    final Map<UUID, String> sendErrors = new HashMap<>();

    final Tx transactions = new Tx();

    @Override
    public Optional<WinningBid> findWinningBid(UUID auctionId) {
        return Optional.ofNullable(winningBids.get(auctionId));
    }

    @Override
    public PaymentAttempt saveFirstAttempt(WinningBid winningBid, String currency, SavedCard card, Instant now) {
        requireTransaction();
        return attempts.values().stream()
                .filter(a -> a.bidId().equals(winningBid.bidId()))
                .max(Comparator.comparing(PaymentAttempt::attemptNumber))
                .orElseGet(() -> {
                    PaymentAttempt attempt = new PaymentAttempt(UUID.randomUUID(), winningBid.auctionId(),
                            winningBid.bidId(), 1, PaymentStatus.PENDING, winningBid.amount(), currency, card, null, now,
                            null);
                    attempts.put(attempt.id(), attempt);
                    return attempt;
                });
    }

    @Override
    public void saveNextAttempt(PaymentAttempt declined, SavedCard card, Instant now) {
        requireTransaction();
        PaymentAttempt attempt = new PaymentAttempt(UUID.randomUUID(), declined.auctionId(), declined.bidId(),
                declined.attemptNumber() + 1, PaymentStatus.PENDING, declined.amount(), declined.currency(), card,
                null, now, declined.recoveryDeadline());
        attempts.put(attempt.id(), attempt);
    }

    @Override
    public Optional<PaymentAttempt> findLast(UUID auctionId) {
        return attempts.values().stream().filter(a -> a.auctionId().equals(auctionId))
                .max(Comparator.comparing(PaymentAttempt::attemptNumber));
    }

    @Override
    public List<UUID> findUnpaidAuctions(UUID userId) {
        return winningBids.values().stream().filter(bid -> bid.bidderId().equals(userId))
                .map(WinningBid::auctionId).sorted().toList();
    }

    @Override
    public List<UUID> findEndedWindows(Instant now, int limit) {
        return winningBids.keySet().stream()
                .filter(auctionId -> findLast(auctionId).filter(last -> last.windowEnded(now)).isPresent())
                .limit(limit).toList();
    }

    @Override
    public void recordProviderReference(UUID attemptId, String providerReference, Instant now) {
        requireTransaction();
        PaymentAttempt a = attempts.get(attemptId);
        if (a.providerReference() == null) {
            attempts.put(a.id(), with(a, a.status(), providerReference, a.recoveryDeadline()));
        }
    }

    @Override
    public void recordSendError(UUID attemptId, String reason, Instant now) {
        requireTransaction();
        if (!attempts.get(attemptId).isSent()) {
            sendErrors.put(attemptId, reason);
        }
    }

    @Override
    public List<PaymentAttempt> findUnsent(Instant createdBefore, int limit) {
        return attempts.values().stream()
                .filter(a -> a.status() == PaymentStatus.PENDING && !a.isSent() && !sendErrors.containsKey(a.id())
                        && a.createdAt().isBefore(createdBefore))
                .limit(limit)
                .toList();
    }

    @Override
    public List<UUID> findWithoutAttempt(Instant closedAfter, Instant closedBefore, int limit) {
        return winningBids.values().stream()
                .filter(bid -> closedAt.get(bid.auctionId()).isAfter(closedAfter)
                        && closedAt.get(bid.auctionId()).isBefore(closedBefore)
                        && attempts.values().stream().noneMatch(a -> a.bidId().equals(bid.bidId())))
                .map(WinningBid::auctionId)
                .limit(limit)
                .toList();
    }

    @Override
    public Optional<PaymentAttempt> findById(UUID attemptId) {
        return Optional.ofNullable(attempts.get(attemptId));
    }

    @Override
    public Optional<PaymentAttempt> findByProviderReference(String providerReference) {
        return attempts.values().stream().filter(a -> providerReference.equals(a.providerReference())).findFirst();
    }

    @Override
    public Optional<PaymentAttempt> lock(UUID attemptId) {
        requireTransaction();
        return findById(attemptId);
    }

    @Override
    public void settle(UUID attemptId, PaymentStatus status, String providerReference, Instant recoveryDeadline,
                       Instant now) {
        requireTransaction();
        PaymentAttempt a = attempts.get(attemptId);
        attempts.put(a.id(), with(a, status, a.providerReference() != null ? a.providerReference() : providerReference,
                recoveryDeadline));
    }

    @Override
    public boolean recordIfNew(String eventId, String type, Instant now) {
        requireTransaction();
        return events.add(eventId);
    }

    @Override
    public void lockAuction(UUID auctionId) {
        requireTransaction();
        lockedAuctions.add(auctionId);
    }

    @Override
    public void recordPayment(UUID auctionId, boolean succeeded) {
        requireTransaction();
        auctionVersions.merge(auctionId, 1L, Long::sum);
        if (succeeded) {
            soldAuctions.add(auctionId);
            winningBids.remove(auctionId); // a SOLD auction has no bid left to charge
        }
    }

    @Override
    public void closeWithoutSale(UUID auctionId) {
        requireTransaction();
        auctionVersions.merge(auctionId, 1L, Long::sum);
        unsoldAuctions.add(auctionId);
        winningBids.remove(auctionId);
    }

    PaymentAttempt only() {
        if (attempts.size() != 1) {
            throw new AssertionError("expected one attempt, found " + attempts.size());
        }
        return attempts.values().iterator().next();
    }

    void makeOlder(UUID attemptId, Instant createdAt) {
        PaymentAttempt a = attempts.get(attemptId);
        attempts.put(a.id(), new PaymentAttempt(a.id(), a.auctionId(), a.bidId(), a.attemptNumber(), a.status(),
                a.amount(), a.currency(), a.card(), a.providerReference(), createdAt, a.recoveryDeadline()));
    }

    private static PaymentAttempt with(PaymentAttempt a, PaymentStatus status, String providerReference,
                                       Instant recoveryDeadline) {
        return new PaymentAttempt(a.id(), a.auctionId(), a.bidId(), a.attemptNumber(), status, a.amount(),
                a.currency(), a.card(), providerReference, a.createdAt(), recoveryDeadline);
    }

    private void requireTransaction() {
        if (!transactions.open) {
            throw new IllegalStateException("A write ran outside a transaction");
        }
    }

    /** Runs the work directly and remembers whether a transaction is open. */
    static final class Tx implements Transactions {

        boolean open;

        @Override
        public <T> T inTransaction(Supplier<T> work) {
            open = true;
            try {
                return work.get();
            } finally {
                open = false;
            }
        }
    }

    /**
     * The payment provider simulator: records every request, can fail on demand, and checks that it is
     * called only after the attempt is saved and outside any transaction.
     */
    static final class SimulatedProvider implements PaymentProvider {

        final List<PaymentRequest> requests = new ArrayList<>();
        int failuresLeft;
        /** Answers every request with a failure that no retry can fix, e.g. an invalid request. */
        boolean refuseForGood;
        boolean enabled = true;
        private final InMemoryPayments store;

        SimulatedProvider(InMemoryPayments store) {
            this.store = store;
        }

        @Override
        public boolean isEnabled() {
            return enabled;
        }

        @Override
        public String createPayment(PaymentRequest request) {
            if (store.transactions.open) {
                throw new AssertionError("The provider was called inside a transaction");
            }
            if (!store.attempts.containsKey(request.attemptId())) {
                throw new AssertionError("The provider was called before the attempt was saved");
            }
            requests.add(request);
            if (refuseForGood) {
                throw PaymentProviderException.permanent("simulated invalid request", "HTTP 400 parameter_unknown",
                        null);
            }
            if (failuresLeft > 0) {
                failuresLeft--;
                throw new PaymentProviderException("simulated timeout", null);
            }
            // Same key, same payment: like Stripe, a retry returns the same PaymentIntent id.
            return "pi_sim_" + request.idempotencyKey();
        }
    }

    /** Records the attempts and reasons told to the team, and whether a transaction was still open. */
    static final class RecordingAlerts implements PaymentAlerts {

        final Map<UUID, List<String>> reasons = new HashMap<>();
        boolean insideTransaction;
        private final InMemoryPayments store;

        RecordingAlerts(InMemoryPayments store) {
            this.store = store;
        }

        @Override
        public void chargeFailed(PaymentAttempt attempt, String reason) {
            reasons.computeIfAbsent(attempt.id(), id -> new ArrayList<>()).add(reason);
            insideTransaction |= store.transactions.open;
        }
    }

    /** Records the auctions announced and whether a transaction was still open. */
    static final class RecordingNotifications implements PaymentNotifications {

        final List<UUID> changed = new ArrayList<>();
        boolean insideTransaction;
        private final InMemoryPayments store;

        RecordingNotifications(InMemoryPayments store) {
            this.store = store;
        }

        @Override
        public void paymentChanged(UUID auctionId) {
            changed.add(auctionId);
            insideTransaction |= store.transactions.open;
        }
    }
}
