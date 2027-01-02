package com.liveauctions.api.auction.application.port.out;

import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.application.port.in.BidFilter;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Bid;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The query side of ADR-0007: the only storage port of AuctionQueryService. Its answers may be a moment
 * old, so a command never uses it.
 */
public interface AuctionQueries {

    /** The auctions that match the filter, the soonest closing first. */
    List<Auction> search(AuctionFilter filter);

    Optional<Auction> findById(UUID id);

    /** The bids of an auction, newest first. */
    List<Bid> history(UUID auctionId);

    /** The newest bids of each of these auctions, newest first (GPW-156). */
    List<Bid> latestBids(Set<UUID> auctionIds, BidFilter filter);
}
