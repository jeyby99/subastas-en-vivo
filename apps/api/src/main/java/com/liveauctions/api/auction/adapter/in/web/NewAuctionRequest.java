package com.liveauctions.api.auction.adapter.in.web;

import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** JSON body of POST /api/auctions (contract schema NewAuction). The seller comes from the token. */
record NewAuctionRequest(String title, String description, Category category, BigDecimal startingPrice,
        OffsetDateTime closesAt, String imageUrl) {

    NewAuction toNewAuction() {
        return new NewAuction(title, description, category, startingPrice,
                closesAt == null ? null : closesAt.toInstant(), imageUrl);
    }
}