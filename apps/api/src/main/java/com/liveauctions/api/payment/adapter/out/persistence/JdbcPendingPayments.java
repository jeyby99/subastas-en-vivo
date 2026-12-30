package com.liveauctions.api.payment.adapter.out.persistence;

import com.liveauctions.api.auction.application.port.out.UnpaidPurchases;
import com.liveauctions.api.payment.domain.PaymentStatus;
import com.liveauctions.api.user.application.port.out.PendingPayments;
import com.liveauctions.api.user.domain.PendingPayment;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The declined purchases that a user has not paid (GPW-85), for their account and for the block of their bids
 * (GPW-86). One query for both, so the account always explains why a bid was refused.
 */
@Component
class JdbcPendingPayments implements PendingPayments, UnpaidPurchases {

    private final JdbcTemplate jdbc;

    JdbcPendingPayments(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Only a declined purchase has a deadline, and its next attempts keep it. */
    @Override
    public List<PendingPayment> of(UUID userId) {
        return jdbc.query("""
                        select a.id, i.title, p.amount, p.recovery_deadline, p.status
                        from bids b
                        join auctions a on a.id = b.auction_id and a.winner_bid_id = b.id
                        join items i on i.id = a.item_id
                        join payment_attempts p on p.bid_id = b.id
                        where b.user_id = ? and a.outcome = 'PENDING' and p.recovery_deadline is not null
                          and not exists (select 1 from payment_attempts n
                                          where n.bid_id = p.bid_id and n.attempt_number > p.attempt_number)
                        order by p.recovery_deadline, a.id
                        """,
                (rs, row) -> new PendingPayment(rs.getObject("id", UUID.class), rs.getString("title"),
                        rs.getBigDecimal("amount"), rs.getTimestamp("recovery_deadline").toInstant(),
                        PaymentStatus.valueOf(rs.getString("status"))),
                userId);
    }

    @Override
    public Optional<UUID> firstUnpaidAuction(UUID userId) {
        return of(userId).stream().map(PendingPayment::auctionId).findFirst();
    }
}
