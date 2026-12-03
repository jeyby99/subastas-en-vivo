package com.liveauctions.api.auction.domain;

import java.util.UUID;

/** No auction has the requested id. */
public class AuctionNotFoundException extends RuntimeException {

    public AuctionNotFoundException(UUID id) {
        super("The auction " + id + " does not exist.");
    }
}