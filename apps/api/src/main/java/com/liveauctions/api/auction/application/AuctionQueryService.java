package com.liveauctions.api.auction.application;

import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.application.port.in.BidFilter;
import com.liveauctions.api.auction.application.port.in.BidHistoryUseCase;
import com.liveauctions.api.auction.application.port.in.GetAuctionUseCase;
import com.liveauctions.api.auction.application.port.in.LatestBidsUseCase;
import com.liveauctions.api.auction.application.port.in.ListAuctionsUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionQueries;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionNotFoundException;
import com.liveauctions.api.auction.domain.Bid;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** The queries of the auction module (ADR-0007): they change nothing and use only AuctionQueries. */
public class AuctionQueryService
        implements ListAuctionsUseCase, GetAuctionUseCase, BidHistoryUseCase, LatestBidsUseCase {

    private final AuctionQueries queries;

    public AuctionQueryService(AuctionQueries queries) {
        this.queries = queries;
    }

    @Override
    public List<Auction> list(AuctionFilter filter) {
        return queries.search(filter);
    }

    @Override
    public Auction get(UUID id) {
        return queries.findById(id).orElseThrow(() -> new AuctionNotFoundException(id));
    }

    @Override
    public List<Bid> history(UUID auctionId) {
        get(auctionId);
        return queries.history(auctionId);
    }

    @Override
    public Map<UUID, List<Bid>> latestBids(Set<UUID> auctionIds, BidFilter filter) {
        Map<UUID, List<Bid>> byAuction = new HashMap<>();
        auctionIds.forEach(id -> byAuction.put(id, new ArrayList<>()));
        queries.latestBids(auctionIds, filter).forEach(bid -> byAuction.get(bid.auctionId()).add(bid));
        return byAuction;
    }
}
