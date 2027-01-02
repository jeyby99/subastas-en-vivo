package com.liveauctions.api.payment.adapter.out.persistence;

import com.liveauctions.api.payment.application.port.out.PaymentCards;
import com.liveauctions.api.payment.domain.CardRegistration;
import com.liveauctions.api.payment.domain.SavedCard;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Customers and card registrations on PostgreSQL (V4__payment_cards.sql), in the caller's transaction. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class JdbcPaymentCards implements PaymentCards {

    private final JdbcTemplate jdbc;

    JdbcPaymentCards(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<String> findCustomer(UUID userId) {
        return jdbc.queryForList("select customer_reference from payment_customers where user_id = ?", String.class,
                userId).stream().findFirst();
    }

    @Override
    public Optional<SavedCard> findCardInUse(UUID userId) {
        return jdbc.query("""
                        select c.customer_reference, r.payment_method_reference
                        from card_registrations r
                        join payment_customers c on c.user_id = r.user_id
                        where r.user_id = ? and r.verified_at is not null
                        order by r.created_at desc
                        limit 1
                        """,
                (rs, row) -> new SavedCard(rs.getString("customer_reference"),
                        rs.getString("payment_method_reference")),
                userId).stream().findFirst();
    }

    /**
     * Two first registrations at the same time name the same customer: the second insert does nothing. The
     * conflict has no column, because both user_id and customer_reference are unique: with only user_id, the
     * second insert could still fail on customer_reference.
     */
    @Override
    public void save(CardRegistration registration) {
        Timestamp startedAt = Timestamp.from(registration.startedAt());
        jdbc.update("""
                        insert into payment_customers (user_id, customer_reference, created_at) values (?, ?, ?)
                        on conflict do nothing
                        """,
                registration.userId(), registration.customerReference(), startedAt);
        jdbc.update("""
                        insert into card_registrations (id, user_id, setup_reference, created_at)
                        values (?, ?, ?, ?)
                        """,
                registration.id(), registration.userId(), registration.setupReference(), startedAt);
    }

    @Override
    public Optional<CardRegistration> lockBySetupReference(String setupReference) {
        return jdbc.query("""
                        select r.id, r.user_id, c.customer_reference, r.setup_reference, r.created_at
                        from card_registrations r
                        join payment_customers c on c.user_id = r.user_id
                        where r.setup_reference = ?
                        for update of r
                        """,
                (rs, row) -> new CardRegistration(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
                        rs.getString("customer_reference"), rs.getString("setup_reference"),
                        rs.getTimestamp("created_at").toInstant()),
                setupReference).stream().findFirst();
    }

    @Override
    public boolean verify(UUID registrationId, String paymentMethodReference, Instant now) {
        return jdbc.update("""
                        update card_registrations set payment_method_reference = ?, verified_at = ?
                        where id = ? and verified_at is null
                        """,
                paymentMethodReference, Timestamp.from(now), registrationId) == 1;
    }
}
