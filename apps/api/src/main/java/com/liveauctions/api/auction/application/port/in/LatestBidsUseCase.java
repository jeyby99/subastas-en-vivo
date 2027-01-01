package com.liveauctions.api.auction.application.port.in;

import com.liveauctions.api.auction.domain.Bid;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Anyone can read the newest bids of several auctions at once (GPW-156). */
public interface LatestBidsUseCase {

    /** One entry for each auction, newest first. The list is empty when no bid matches. */
    Map<UUID, List<Bid>> latestBids(Set<UUID> auctionIds, BidFilter filter);
}
