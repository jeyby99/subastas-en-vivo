package com.liveauctions.api.payment.adapter.out.persistence;

import com.liveauctions.api.payment.application.port.out.AuctionSettlement;
import com.liveauctions.api.payment.application.port.out.PaymentAttempts;
import com.liveauctions.api.payment.application.port.out.ProviderEvents;
import com.liveauctions.api.payment.domain.PaymentAttempt;
import com.liveauctions.api.payment.domain.PaymentStatus;
import com.liveauctions.api.payment.domain.SavedCard;
import com.liveauctions.api.payment.domain.WinningBid;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Outbound adapter of the Payments context on PostgreSQL (V2__payments.sql). Plain SQL, because the
 * rules live in the database: ON CONFLICT keeps one first attempt per bid and one row per provider
 * event, and FOR UPDATE takes the row locks. Every method runs in the caller's transaction.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class JdbcPaymentStore implements PaymentAttempts, ProviderEvents, AuctionSettlement {

    private static final String SELECT_ATTEMPT = """
            select p.id, b.auction_id, p.bid_id, p.attempt_number, p.status, p.amount, p.currency,
                   p.customer_reference, p.payment_method_reference, p.provider_reference, p.created_at,
                   p.recovery_deadline
            from payment_attempts p
            join bids b on b.id = p.bid_id
            """;

    private final JdbcTemplate jdbc;

    JdbcPaymentStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<WinningBid> findWinningBid(UUID auctionId) {
        return jdbc.query("""
                        select a.id as auction_id, b.id as bid_id, b.user_id, b.amount
                        from auctions a
                        join bids b on b.id = a.winner_bid_id and b.auction_id = a.id
                        where a.id = ? and a.status = 'CLOSED' and a.outcome = 'PENDING' and b.status = 'WON'
                        """,
                (rs, row) -> new WinningBid(rs.getObject("auction_id", UUID.class), rs.getObject("bid_id", UUID.class),
                        rs.getObject("user_id", UUID.class), rs.getBigDecimal("amount")),
                auctionId).stream().findFirst();
    }

    @Override
    public PaymentAttempt saveFirstAttempt(WinningBid winningBid, String currency, SavedCard card, Instant now) {
        jdbc.update("""
                        insert into payment_attempts (id, bid_id, attempt_number, status, amount, currency,
                                                      customer_reference, payment_method_reference,
                                                      created_at, updated_at)
                        values (?, ?, 1, 'PENDING', ?, ?, ?, ?, ?, ?)
                        on conflict (bid_id, attempt_number) do nothing
                        """,
                UUID.randomUUID(), winningBid.bidId(), winningBid.amount(), currency,
                card == null ? null : card.customerReference(), card == null ? null : card.paymentMethodReference(),
                Timestamp.from(now), Timestamp.from(now));
        return jdbc.query(SELECT_ATTEMPT + "where p.bid_id = ? order by p.attempt_number desc limit 1",
                JdbcPaymentStore::attempt, winningBid.bidId()).get(0);
    }

    @Override
    public void saveNextAttempt(PaymentAttempt declined, SavedCard card, Instant now) {
        jdbc.update("""
                        insert into payment_attempts (id, bid_id, attempt_number, status, amount, currency,
                                                      customer_reference, payment_method_reference,
                                                      recovery_deadline, created_at, updated_at)
                        values (?, ?, ?, 'PENDING', ?, ?, ?, ?, ?, ?, ?)
                        """,
                UUID.randomUUID(), declined.bidId(), declined.attemptNumber() + 1, declined.amount(),
                declined.currency(), card.customerReference(), card.paymentMethodReference(),
                Timestamp.from(declined.recoveryDeadline()), Timestamp.from(now), Timestamp.from(now));
    }

    @Override
    public Optional<PaymentAttempt> findLast(UUID auctionId) {
        return jdbc.query(SELECT_ATTEMPT + "where b.auction_id = ? order by p.attempt_number desc limit 1",
                JdbcPaymentStore::attempt, auctionId).stream().findFirst();
    }

    @Override
    public List<UUID> findUnpaidAuctions(UUID userId) {
        return jdbc.query("""
                        select a.id
                        from auctions a
                        join bids b on b.id = a.winner_bid_id and b.auction_id = a.id
                        where b.user_id = ? and a.status = 'CLOSED' and a.outcome = 'PENDING'
                        order by a.id
                        """,
                (rs, row) -> rs.getObject("id", UUID.class), userId);
    }

    @Override
    public List<UUID> findEndedWindows(Instant now, int limit) {
        return jdbc.query("""
                        select a.id
                        from payment_attempts p
                        join bids b on b.id = p.bid_id
                        join auctions a on a.id = b.auction_id and a.winner_bid_id = b.id
                        where p.status = 'FAILED' and p.recovery_deadline <= ? and a.outcome = 'PENDING'
                          and not exists (select 1 from payment_attempts n
                                          where n.bid_id = p.bid_id and n.attempt_number > p.attempt_number)
                        order by p.recovery_deadline
                        limit ?
                        """,
                (rs, row) -> rs.getObject("id", UUID.class), Timestamp.from(now), limit);
    }

    @Override
    public void recordProviderReference(UUID attemptId, String providerReference, Instant now) {
        jdbc.update("""
                        update payment_attempts set provider_reference = ?, updated_at = ?
                        where id = ? and provider_reference is null
                        """,
                providerReference, Timestamp.from(now), attemptId);
    }

    @Override
    public void recordSendError(UUID attemptId, String reason, Instant now) {
        jdbc.update("""
                        update payment_attempts set send_error = left(?, 255), updated_at = ?
                        where id = ? and provider_reference is null
                        """,
                reason, Timestamp.from(now), attemptId);
    }

    @Override
    public List<PaymentAttempt> findUnsent(Instant createdBefore, int limit) {
        return jdbc.query(SELECT_ATTEMPT + """
                        where p.status = 'PENDING' and p.provider_reference is null and p.send_error is null
                          and p.created_at < ?
                        order by p.created_at
                        limit ?
                        """,
                JdbcPaymentStore::attempt, Timestamp.from(createdBefore), limit);
    }

    @Override
    public List<UUID> findWithoutAttempt(Instant closedAfter, Instant closedBefore, int limit) {
        return jdbc.query("""
                        select a.id
                        from auctions a
                        join bids b on b.id = a.winner_bid_id and b.auction_id = a.id
                        where a.status = 'CLOSED' and a.outcome = 'PENDING' and b.status = 'WON'
                          and a.closes_at > ? and a.closes_at < ?
                          and not exists (select 1 from payment_attempts p where p.bid_id = b.id)
                        order by a.closes_at
                        limit ?
                        """,
                (rs, row) -> rs.getObject("id", UUID.class), Timestamp.from(closedAfter),
                Timestamp.from(closedBefore), limit);
    }

    @Override
    public Optional<PaymentAttempt> findById(UUID attemptId) {
        return jdbc.query(SELECT_ATTEMPT + "where p.id = ?", JdbcPaymentStore::attempt, attemptId).stream().findFirst();
    }

    @Override
    public Optional<PaymentAttempt> findByProviderReference(String providerReference) {
        return jdbc.query(SELECT_ATTEMPT + "where p.provider_reference = ?", JdbcPaymentStore::attempt,
                providerReference).stream().findFirst();
    }

    @Override
    public Optional<PaymentAttempt> lock(UUID attemptId) {
        return jdbc.query(SELECT_ATTEMPT + "where p.id = ? for update of p", JdbcPaymentStore::attempt, attemptId)
                .stream().findFirst();
    }

    @Override
    public void settle(UUID attemptId, PaymentStatus status, String providerReference, Instant recoveryDeadline,
                       Instant now) {
        jdbc.update("""
                        update payment_attempts
                        set status = ?, provider_reference = coalesce(provider_reference, ?),
                            recovery_deadline = ?, updated_at = ?
                        where id = ? and status = 'PENDING'
                        """,
                status.name(), providerReference,
                recoveryDeadline == null ? null : Timestamp.from(recoveryDeadline), Timestamp.from(now), attemptId);
    }

    @Override
    public boolean recordIfNew(String eventId, String type, Instant now) {
        return jdbc.update("""
                        insert into provider_events (event_id, type, received_at) values (?, ?, ?)
                        on conflict (event_id) do nothing
                        """,
                eventId, type, Timestamp.from(now)) == 1;
    }

    @Override
    public void lockAuction(UUID auctionId) {
        jdbc.query("select id from auctions where id = ? for update", (rs, row) -> rs.getObject(1), auctionId);
    }

    @Override
    public void recordPayment(UUID auctionId, boolean succeeded) {
        jdbc.update("""
                        update auctions
                        set outcome = case when ? then 'SOLD' else outcome end, version = version + 1
                        where id = ?
                        """,
                succeeded, auctionId);
    }

    @Override
    public void closeWithoutSale(UUID auctionId) {
        jdbc.update("update auctions set outcome = 'CLOSED_WITHOUT_SALE', version = version + 1 where id = ?",
                auctionId);
    }

    private static PaymentAttempt attempt(ResultSet rs, int row) throws SQLException {
        String customer = rs.getString("customer_reference");
        Timestamp deadline = rs.getTimestamp("recovery_deadline");
        return new PaymentAttempt(
                rs.getObject("id", UUID.class),
                rs.getObject("auction_id", UUID.class),
                rs.getObject("bid_id", UUID.class),
                rs.getInt("attempt_number"),
                PaymentStatus.valueOf(rs.getString("status")),
                rs.getBigDecimal("amount"),
                rs.getString("currency"),
                customer == null ? null : new SavedCard(customer, rs.getString("payment_method_reference")),
                rs.getString("provider_reference"),
                rs.getTimestamp("created_at").toInstant(),
                deadline == null ? null : deadline.toInstant());
    }
}
