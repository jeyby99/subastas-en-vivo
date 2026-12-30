package com.liveauctions.api.auction.domain;

/** The auction no longer accepts bids: it is not open or its closing time has passed. */
public class AuctionClosedException extends BidRejectedException {

    public AuctionClosedException() {
        super(BidRejection.AUCTION_CLOSED, "This auction is closed.");
    }
}