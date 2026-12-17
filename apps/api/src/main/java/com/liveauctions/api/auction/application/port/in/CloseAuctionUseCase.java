package com.liveauctions.api.auction.application.port.in;

/** Closes the auctions whose closing time has passed (GPW-130) and records their winner (GPW-131). */
public interface CloseAuctionUseCase {

    /** Closes every due auction, each in its own transaction; returns how many were closed. */
    int closeDueAuctions();
}
