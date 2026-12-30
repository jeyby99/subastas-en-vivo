package com.liveauctions.api.auction.adapter.out.persistence;

import com.liveauctions.api.auction.application.port.out.RejectedBids;
import com.liveauctions.api.auction.domain.BidRejection;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class JdbcRejectedBids implements RejectedBids {

    private final JdbcTemplate jdbc;

    JdbcRejectedBids(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(UUID auctionId, UUID bidderId, BigDecimal amount, BidRejection reason, Instant now) {
        jdbc.update("""
                        insert into rejected_bids (id, auction_id, user_id, amount, reason, created_at)
                        values (?, ?, ?, ?, ?, ?)
                        """,
                UUID.randomUUID(), auctionId, bidderId, amount, reason.name(), Timestamp.from(now));
    }
}
