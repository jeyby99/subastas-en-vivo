package com.liveauctions.api.auction.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** What a buyer sends to bid; the constructor rejects any value that breaks a rule. */
public record NewBid(BigDecimal amount, String idempotencyKey) {

    private static final int MAXIMUM_KEY_LENGTH = 100;

    public NewBid {
        if (amount == null || amount.signum() <= 0) {
            throw new InvalidAuctionException("amount", "The amount must be greater than zero.");
        }
        if (amount.compareTo(NewAuction.MAXIMUM_AMOUNT) > 0) {
            throw new InvalidAuctionException("amount", "The amount can be at most 999999.99.");
        }
        if (amount.stripTrailingZeros().scale() > 2) {
            throw new InvalidAuctionException("amount", "The amount can have at most two decimals.");
        }
        amount = amount.setScale(2, RoundingMode.UNNECESSARY);

        idempotencyKey = idempotencyKey == null ? "" : idempotencyKey.strip();
        if (idempotencyKey.isEmpty() || idempotencyKey.length() > MAXIMUM_KEY_LENGTH) {
            throw new InvalidAuctionException("idempotencyKey",
                    "The Idempotency-Key header must have between 1 and 100 characters.");
        }
    }
}