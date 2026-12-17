package com.liveauctions.api.auction.application.port.out;

import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Bid;

/** Tells connected clients what changed. The realtime adapter decides how (STOMP today). */
public interface AuctionEvents {

    /** Called after the bid's transaction has committed. Must not throw: the bid is already saved. */
    void bidAccepted(Auction auction, Bid bid);

    /** Called after the closing transaction has committed (GPW-130). Must not throw: the close is saved. */
    void auctionClosed(Auction auction);
}