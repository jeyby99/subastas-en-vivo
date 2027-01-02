package com.liveauctions.api.auction.adapter.out.persistence;

import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.application.port.in.BidFilter;
import com.liveauctions.api.auction.application.port.out.AuctionQueries;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Bid;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.annotation.Fallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The queries on the primary database (ADR-0007), for when there is no replica or it cannot answer.
 * ReplicaFirstAuctionQueries decides.
 */
@Component
@Fallback
@Transactional(readOnly = true)
class AuctionQueryAdapter implements AuctionQueries {

    private final AuctionJpaRepository auctions;
    private final BidJpaRepository bids;
    private final JdbcTemplate jdbc;

    AuctionQueryAdapter(AuctionJpaRepository auctions, BidJpaRepository bids, JdbcTemplate jdbc) {
        this.auctions = auctions;
        this.bids = bids;
        this.jdbc = jdbc;
    }

    @Override
    public List<Auction> search(AuctionFilter filter) {
        return auctions.search(filter.status(), filter.category(), likePattern(filter.q()))
                .stream()
                .map(AuctionEntity::toDomain)
                .toList();
    }

    @Override
    public Optional<Auction> findById(UUID id) {
        return auctions.findWithItemAndSeller(id).map(AuctionEntity::toDomain);
    }

    @Override
    public List<Bid> history(UUID auctionId) {
        return bids.history(auctionId).stream().map(BidEntity::toDomain).toList();
    }

    @Override
    public List<Bid> latestBids(Set<UUID> auctionIds, BidFilter filter) {
        return LatestBidsSql.read(jdbc, auctionIds, filter);
    }

    /** Builds a case-insensitive LIKE pattern; %, _ and ! typed by the user are matched literally. */
    static String likePattern(String q) {
        if (q == null) {
            return null;
        }
        String escaped = q.toLowerCase(Locale.ROOT)
                .replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
        return "%" + escaped + "%";
    }
}
