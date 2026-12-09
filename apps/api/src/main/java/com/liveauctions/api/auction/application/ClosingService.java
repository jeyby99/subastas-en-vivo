package com.liveauctions.api.auction.application;

import com.liveauctions.api.auction.application.port.in.CloseAuctionUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.application.port.out.BidRepository;
import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.auction.domain.Auction;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

/**
 * Closes due auctions (GPW-130) and records their single winner (GPW-131). Each auction is closed in
 * its own short transaction under the same row lock as bids (ADR-0002), so a bid and the close never
 * run at the same time. The status event goes out only after the commit.
 */
public class ClosingService implements CloseAuctionUseCase {

    /** How many due auctions one run closes at most; the next run takes the rest. */
    static final int BATCH_SIZE = 100;

    private static final System.Logger LOG = System.getLogger(ClosingService.class.getName());

    private final AuctionRepository auctions;
    private final BidRepository bids;
    private final Transactions transactions;
    private final AuctionEvents events;
    private final Clock clock;

    public ClosingService(AuctionRepository auctions, BidRepository bids, Transactions transactions,
                          AuctionEvents events, Clock clock) {
        this.auctions = auctions;
        this.bids = bids;
        this.transactions = transactions;
        this.events = events;
        this.clock = clock;
    }

    @Override
    public int closeDueAuctions() {
        int closed = 0;
        for (UUID auctionId : auctions.findDueIds(clock.instant(), BATCH_SIZE)) {
            try {
                Optional<Auction> result = transactions.inTransaction(() -> closeLocked(auctionId));
                // inTransaction has returned, so the close is committed before anyone hears about it.
                if (result.isPresent()) {
                    events.auctionClosed(result.get());
                    closed++;
                }
            } catch (RuntimeException e) {
                // One failing auction must not stop the others; the next run tries it again.
                LOG.log(System.Logger.Level.WARNING, "Could not close auction " + auctionId, e);
            }
        }
        return closed;
    }

    /** Inside the lock the auction is read again: a concurrent run may have closed it already. */
    private Optional<Auction> closeLocked(UUID auctionId) {
        Optional<Auction> locked = bids.lockAuction(auctionId);
        if (locked.isEmpty() || !locked.get().isDueAt(clock.instant())) {
            return Optional.empty();
        }
        bids.close(locked.get());
        return auctions.findById(auctionId);
    }
}
