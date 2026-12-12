package com.liveauctions.api.auction.application.port.in;

import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.NewAuction;
import java.util.UUID;

/** A seller publishes an item; the auction opens at once. */
public interface PublishAuctionUseCase {

    Auction publish(UUID sellerId, NewAuction newAuction);
}