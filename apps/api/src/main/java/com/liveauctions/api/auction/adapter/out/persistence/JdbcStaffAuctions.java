package com.liveauctions.api.auction.adapter.out.persistence;

import com.liveauctions.api.auction.application.port.in.StaffAuction;
import com.liveauctions.api.auction.application.port.out.StaffAuctions;
import com.liveauctions.api.auction.domain.AuctionOutcome;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.payment.domain.PaymentStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * One read query for the page of the staff (GPW-146). Plain SQL and not the entities, so the e-mails stay
 * out of every other query. The payment is the latest attempt of the winning bid, as in AuctionEntity.
 */
@Component
class JdbcStaffAuctions implements StaffAuctions {

    private final JdbcTemplate jdbc;

    JdbcStaffAuctions(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<StaffAuction> newestFirst(long offset, int limit) {
        return jdbc.query("""
                select a.id, i.title, a.status, a.outcome, a.current_price, a.bid_count, a.closes_at,
                       seller.display_name as seller_name, seller.email as seller_email,
                       winner.display_name as winner_name, winner.email as winner_email,
                       (select p.status from payment_attempts p
                        where p.bid_id = a.winner_bid_id
                        order by p.attempt_number desc
                        limit 1) as payment_status
                from auctions a
                join items i on i.id = a.item_id
                join users seller on seller.id = i.seller_id
                left join bids b on b.id = a.winner_bid_id
                left join users winner on winner.id = b.user_id
                order by a.created_at desc, a.id
                limit ? offset ?
                """, JdbcStaffAuctions::auction, limit, offset);
    }

    private static StaffAuction auction(ResultSet row, int number) throws SQLException {
        String payment = row.getString("payment_status");
        return new StaffAuction(
                row.getObject("id", UUID.class),
                row.getString("title"),
                AuctionStatus.valueOf(row.getString("status")),
                AuctionOutcome.valueOf(row.getString("outcome")),
                row.getBigDecimal("current_price"),
                row.getInt("bid_count"),
                row.getTimestamp("closes_at").toInstant(),
                row.getString("seller_name"),
                row.getString("seller_email"),
                row.getString("winner_name"),
                row.getString("winner_email"),
                payment == null ? null : PaymentStatus.valueOf(payment));
    }
}
