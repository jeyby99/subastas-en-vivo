package com.liveauctions.api.auction.application.port.in;

import com.liveauctions.api.auction.domain.Bid;
import java.util.List;
import java.util.UUID;

/** Anyone can read the bids of an auction, newest first. */
public interface BidHistoryUseCase {

    List<Bid> history(UUID auctionId);
}