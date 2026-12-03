package com.liveauctions.api.auction.domain;

/** A seller tried to bid on their own auction. */
public class SellerCannotBidException extends RuntimeException {

    public SellerCannotBidException() {
        super("You cannot bid on your own auction.");
    }
}