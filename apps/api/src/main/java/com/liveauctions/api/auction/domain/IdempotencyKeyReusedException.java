package com.liveauctions.api.auction.domain;

/** The same Idempotency-Key came back with other data (GPW-229): nothing is changed. */
public class IdempotencyKeyReusedException extends RuntimeException {

    public IdempotencyKeyReusedException() {
        super("This Idempotency-Key was already used with other data.");
    }
}
