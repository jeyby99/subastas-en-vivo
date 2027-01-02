package com.liveauctions.api.auction.application.port.in;

import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.InvalidAuctionException;

/** Optional filters of the auction list; a null field means "any". */
public record AuctionFilter(AuctionStatus status, Category category, String q) {

    public AuctionFilter {
        q = q == null || q.isBlank() ? null : q.strip();
        if (q != null && q.length() > 100) {
            throw new InvalidAuctionException("q", "The search text can have at most 100 characters.");
        }
        // PostgreSQL cannot read this character, so the mistake of a client would be a failure of the server.
        if (q != null && q.indexOf('\0') >= 0) {
            throw new InvalidAuctionException("q", "The search text has a character that is not valid.");
        }
    }

    public static AuctionFilter none() {
        return new AuctionFilter(null, null, null);
    }
}