package com.liveauctions.api.payment.application;

import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.payment.application.port.in.EndRecoveryUseCase;
import com.liveauctions.api.payment.application.port.out.AuctionSettlement;
import com.liveauctions.api.payment.application.port.out.PaymentAttempts;
import com.liveauctions.api.payment.application.port.out.PaymentNotifications;
import java.time.Clock;
import java.util.UUID;

/**
 * Ends the 24 hours of a declined winner (GPW-89). Each auction has its own transaction and is read again under
 * its lock, because a new card may have started another charge a moment before.
 *
 * <p>Until GPW-88 charges the next bidder, the auction closes without a sale: a temporary exception to BR-011.
 */
public class EndRecoveryService implements EndRecoveryUseCase {

    static final int BATCH_SIZE = 20;

    private static final System.Logger LOG = System.getLogger(EndRecoveryService.class.getName());

    private final PaymentAttempts attempts;
    private final AuctionSettlement settlement;
    private final PaymentNotifications notifications;
    private final Transactions transactions;
    private final Clock clock;

    public EndRecoveryService(PaymentAttempts attempts, AuctionSettlement settlement,
                              PaymentNotifications notifications, Transactions transactions, Clock clock) {
        this.attempts = attempts;
        this.settlement = settlement;
        this.notifications = notifications;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Override
    public int closeUnpaidAuctions() {
        int closed = 0;
        for (UUID auctionId : transactions.inTransaction(
                () -> attempts.findEndedWindows(clock.instant(), BATCH_SIZE))) {
            try {
                if (transactions.inTransaction(() -> closeIfStillUnpaid(auctionId))) {
                    notifications.paymentChanged(auctionId);
                    closed++;
                }
            } catch (RuntimeException e) {
                // One failing auction must not stop the others; the next run tries it again.
                LOG.log(System.Logger.Level.WARNING, "Could not end the payment window of auction " + auctionId, e);
            }
        }
        return closed;
    }

    private boolean closeIfStillUnpaid(UUID auctionId) {
        settlement.lockAuction(auctionId);
        boolean unpaid = attempts.findWinningBid(auctionId).isPresent() // empty when it was sold or closed already
                && attempts.findLast(auctionId).filter(last -> last.windowEnded(clock.instant())).isPresent();
        if (unpaid) {
            settlement.closeWithoutSale(auctionId);
        }
        return unpaid;
    }
}
