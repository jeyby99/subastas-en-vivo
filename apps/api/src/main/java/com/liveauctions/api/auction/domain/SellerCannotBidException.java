package com.liveauctions.api.auction.domain;

/** A seller tried to bid on their own auction. */
public class SellerCannotBidException extends BidRejectedException {

    public SellerCannotBidException() {
        super(BidRejection.SELLER_CANNOT_BID, "You cannot bid on your own auction.");
    }
}