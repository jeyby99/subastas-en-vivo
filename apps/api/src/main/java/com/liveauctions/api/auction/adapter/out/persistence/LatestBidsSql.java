package com.liveauctions.api.auction.adapter.out.persistence;

import com.liveauctions.api.auction.application.port.in.BidFilter;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.BidStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The newest bids of several auctions with one statement (GPW-156). The primary and the replica share it. The
 * lateral join reads only the first rows of each auction in ix_bids_auction_created_at.
 */
final class LatestBidsSql {

    private LatestBidsSql() {
    }

    static List<Bid> read(JdbcTemplate database, Set<UUID> auctionIds, BidFilter filter) {
        String ofOnePerson = filter.bidderId() == null ? "" : "and user_id = ?";
        return database.query("""
                        select b.id, b.auction_id, b.user_id, u.display_name, b.amount, b.status, b.idempotency_key,
                               b.created_at
                        from unnest(?) as wanted(auction_id)
                        cross join lateral (
                            select * from bids
                            where auction_id = wanted.auction_id %s
                            order by created_at desc
                            limit ?
                        ) b
                        join users u on u.id = b.user_id
                        order by b.created_at desc
                        """.formatted(ofOnePerson),
                statement -> {
                    int position = 0;
                    statement.setArray(++position,
                            statement.getConnection().createArrayOf("uuid", auctionIds.toArray()));
                    if (filter.bidderId() != null) {
                        statement.setObject(++position, filter.bidderId());
                    }
                    statement.setInt(++position, filter.first());
                },
                LatestBidsSql::bid);
    }

    static Bid bid(ResultSet rs, int row) throws SQLException {
        return new Bid(rs.getObject("id", UUID.class), rs.getObject("auction_id", UUID.class),
                rs.getObject("user_id", UUID.class), rs.getString("display_name"), rs.getBigDecimal("amount"),
                BidStatus.valueOf(rs.getString("status")), rs.getString("idempotency_key"),
                rs.getTimestamp("created_at").toInstant());
    }
}
