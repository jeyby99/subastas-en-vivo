package com.liveauctions.api.auction.application.port.out;

import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.RejectedBid;

/** Tells connected clients what changed. The realtime adapter decides how (STOMP today). */
public interface AuctionEvents {

    /** Called after the bid's transaction has committed. Must not throw: the bid is already saved. */
    void bidAccepted(Auction auction, Bid bid);

    /** Called after the record of the bid has committed (GPW-80). Only the audit trail uses it: no screen shows it. */
    default void bidRejected(RejectedBid bid) {
    }

    /**
     * Called after the transaction of a first publish has committed, never for a replay (GPW-229). No
     * client listens to a list topic yet, so the STOMP adapter sends nothing; GPW-227 clears the cached
     * lists here.
     */
    default void auctionPublished(Auction auction) {
    }

    /** Called after the closing transaction has committed (GPW-130). Must not throw: the close is saved. */
    void auctionClosed(Auction auction);
}