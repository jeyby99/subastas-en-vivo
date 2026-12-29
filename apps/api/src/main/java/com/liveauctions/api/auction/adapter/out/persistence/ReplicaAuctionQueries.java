package com.liveauctions.api.auction.adapter.out.persistence;

import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.application.port.out.AuctionQueries;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionOutcome;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.BidStatus;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.Seller;
import com.liveauctions.api.auction.domain.Winner;
import com.liveauctions.api.payment.domain.PaymentStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The three queries of the auctions on the read replica (ADR-0007). Plain SQL, because JPA belongs to
 * the primary database. It must answer the same as AuctionQueryAdapter; ReplicaAuctionQueriesTest compares them.
 */
class ReplicaAuctionQueries implements AuctionQueries {

    private static final String SELECT_AUCTION = """
            select a.id, a.current_price, a.minimum_raise, a.bid_count, a.leader_id, a.winner_bid_id, a.status,
                   a.outcome, a.closes_at, a.version, a.created_at,
                   i.title, i.description, i.category, i.image_url, i.starting_price,
                   s.id as seller_id, s.display_name as seller_name, s.city as seller_city,
                   l.display_name as leader_name,
                   (select p.status from payment_attempts p
                    where p.bid_id = a.winner_bid_id
                    order by p.attempt_number desc
                    limit 1) as payment_status
            from auctions a
            join items i on i.id = a.item_id
            join users s on s.id = i.seller_id
            left join users l on l.id = a.leader_id
            """;

    private final JdbcTemplate replica;

    ReplicaAuctionQueries(JdbcTemplate replica) {
        this.replica = replica;
    }

    @Override
    public List<Auction> search(AuctionFilter filter) {
        StringBuilder sql = new StringBuilder(SELECT_AUCTION).append("where true");
        List<Object> values = new ArrayList<>();
        if (filter.status() != null) {
            sql.append(" and a.status = ?");
            values.add(filter.status().name());
        }
        if (filter.category() != null) {
            sql.append(" and i.category = ?");
            values.add(filter.category().name());
        }
        String pattern = AuctionQueryAdapter.likePattern(filter.q());
        if (pattern != null) {
            sql.append(" and (lower(i.title) like ? escape '!' or lower(i.description) like ? escape '!')");
            values.add(pattern);
            values.add(pattern);
        }
        return replica.query(sql.append(" order by a.closes_at asc").toString(), ReplicaAuctionQueries::auction,
                values.toArray());
    }

    @Override
    public Optional<Auction> findById(UUID id) {
        return replica.query(SELECT_AUCTION + "where a.id = ?", ReplicaAuctionQueries::auction, id)
                .stream().findFirst();
    }

    @Override
    public List<Bid> history(UUID auctionId) {
        return replica.query("""
                        select b.id, b.auction_id, b.user_id, u.display_name, b.amount, b.status, b.idempotency_key,
                               b.created_at
                        from bids b
                        join users u on u.id = b.user_id
                        where b.auction_id = ?
                        order by b.created_at desc
                        """,
                (rs, row) -> new Bid(id(rs, "id"), id(rs, "auction_id"), id(rs, "user_id"),
                        rs.getString("display_name"), rs.getBigDecimal("amount"),
                        BidStatus.valueOf(rs.getString("status")), rs.getString("idempotency_key"),
                        rs.getTimestamp("created_at").toInstant()),
                auctionId);
    }

    private static Auction auction(ResultSet rs, int row) throws SQLException {
        AuctionStatus status = AuctionStatus.valueOf(rs.getString("status"));
        UUID leaderId = id(rs, "leader_id");
        UUID winnerBidId = id(rs, "winner_bid_id");
        String payment = rs.getString("payment_status");
        // The same rule as AuctionEntity: the winner is the leader of a closed auction with a winning bid.
        Winner winner = status == AuctionStatus.CLOSED && winnerBidId != null && leaderId != null
                ? new Winner(leaderId, rs.getString("leader_name")) : null;
        return new Auction(
                id(rs, "id"),
                new Seller(id(rs, "seller_id"), rs.getString("seller_name"), rs.getString("seller_city")),
                rs.getString("title"),
                rs.getString("description"),
                Category.valueOf(rs.getString("category")),
                rs.getString("image_url"),
                rs.getBigDecimal("starting_price"),
                rs.getBigDecimal("current_price"),
                rs.getBigDecimal("minimum_raise"),
                rs.getInt("bid_count"),
                leaderId,
                winnerBidId,
                status,
                AuctionOutcome.valueOf(rs.getString("outcome")),
                winner,
                payment == null ? null : PaymentStatus.valueOf(payment),
                rs.getTimestamp("closes_at").toInstant(),
                rs.getLong("version"),
                rs.getTimestamp("created_at").toInstant());
    }

    private static UUID id(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, UUID.class);
    }
}
