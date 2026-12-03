package com.liveauctions.api.auction.domain;

/** The auction no longer accepts bids: it is not open or its closing time has passed. */
public class AuctionClosedException extends RuntimeException {

    public AuctionClosedException() {
        super("This auction is closed.");
    }
}