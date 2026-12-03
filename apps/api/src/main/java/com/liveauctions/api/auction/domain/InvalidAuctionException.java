package com.liveauctions.api.auction.domain;

/** A business rule of a new auction is broken; {@link #field()} names the field. */
public class InvalidAuctionException extends RuntimeException {

    private final String field;

    public InvalidAuctionException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}