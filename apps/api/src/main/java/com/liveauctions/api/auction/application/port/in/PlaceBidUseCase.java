package com.liveauctions.api.auction.application.port.in;

import com.liveauctions.api.auction.domain.NewBid;
import java.util.UUID;

/** A buyer bids on an open auction. */
public interface PlaceBidUseCase {

    BidPlacement place(UUID auctionId, UUID bidderId, NewBid newBid);
}