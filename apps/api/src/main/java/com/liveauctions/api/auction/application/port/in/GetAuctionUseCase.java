package com.liveauctions.api.auction.application.port.in;

import com.liveauctions.api.auction.domain.Auction;
import java.util.UUID;

/** Full details of one auction. */
public interface GetAuctionUseCase {

    /** @throws com.liveauctions.api.auction.domain.AuctionNotFoundException if the id does not exist */
    Auction get(UUID id);
}