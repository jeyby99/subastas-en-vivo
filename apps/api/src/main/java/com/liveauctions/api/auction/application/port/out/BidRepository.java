package com.liveauctions.api.auction.application.port.out;

import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.NewBid;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** What placing and reading bids needs from storage. The persistence adapter decides how. */
public interface BidRepository {

    /** Reads the auction and locks its row until the transaction ends (ADR-0002). */
    Optional<Auction> lockAuction(UUID auctionId);

    /** The bid this buyer already placed with the same key, if the request is a retry. */
    Optional<Bid> findRetry(UUID auctionId, UUID bidderId, String idempotencyKey);

    /**
     * Marks the current leading bid OUTBID, saves the new ACCEPTED bid and moves the auction's
     * price, bid count, leader and version. Must run inside the transaction that holds the lock.
     */
    Bid accept(Auction auction, UUID bidderId, NewBid newBid, Instant now);

    /**
     * Closes the auction (GPW-130, GPW-131): the leading ACCEPTED bid becomes WON and is recorded as the
     * winner, every other bid becomes LOST, and the status, outcome and version move. Must run inside the
     * transaction that holds the lock.
     */
    void close(Auction auction);

    /** The bids of an auction, newest first. */
    List<Bid> history(UUID auctionId);
}