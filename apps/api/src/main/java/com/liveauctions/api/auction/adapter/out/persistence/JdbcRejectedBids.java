package com.liveauctions.api.auction.adapter.out.persistence;

import com.liveauctions.api.auction.application.port.out.RejectedBids;
import com.liveauctions.api.auction.domain.RejectedBid;
import java.sql.Timestamp;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class JdbcRejectedBids implements RejectedBids {

    private final JdbcTemplate jdbc;

    JdbcRejectedBids(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(RejectedBid bid) {
        jdbc.update("""
                        insert into rejected_bids (id, auction_id, user_id, amount, reason, created_at)
                        values (?, ?, ?, ?, ?, ?)
                        """,
                bid.id(), bid.auctionId(), bid.bidderId(), bid.amount(), bid.reason().name(), Timestamp.from(bid.at()));
    }
}
