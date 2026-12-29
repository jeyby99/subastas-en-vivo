package com.liveauctions.api.payment.adapter.out.persistence;

import com.liveauctions.api.auction.application.port.out.PaymentHistory;
import com.liveauctions.api.payment.domain.PaymentStatus;
import com.liveauctions.api.payment.domain.PaymentStep;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class JdbcPaymentHistory implements PaymentHistory {

    private final JdbcTemplate jdbc;

    JdbcPaymentHistory(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<PaymentStep> of(UUID auctionId) {
        return jdbc.query("""
                        select p.bid_id, p.attempt_number, p.status, p.amount, p.updated_at
                        from payment_attempts p
                        join bids b on b.id = p.bid_id
                        where b.auction_id = ?
                        order by p.created_at, p.attempt_number
                        """,
                (rs, row) -> new PaymentStep(rs.getObject("bid_id", UUID.class), rs.getInt("attempt_number"),
                        PaymentStatus.valueOf(rs.getString("status")), rs.getBigDecimal("amount"),
                        rs.getTimestamp("updated_at").toInstant()),
                auctionId);
    }
}
