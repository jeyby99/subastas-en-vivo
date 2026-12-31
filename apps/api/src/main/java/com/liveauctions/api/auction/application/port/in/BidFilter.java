package com.liveauctions.api.auction.application.port.in;

import com.liveauctions.api.auction.domain.InvalidAuctionException;
import java.util.UUID;

/** Which bids of each auction: the newest ones, at most {@code first}, and only of one person with a bidderId. */
public record BidFilter(UUID bidderId, int first) {

    private static final int MAXIMUM = 100;

    public BidFilter {
        if (first < 1 || first > MAXIMUM) {
            throw new InvalidAuctionException("first", "The number of bids must be from 1 to " + MAXIMUM + ".");
        }
    }
}
