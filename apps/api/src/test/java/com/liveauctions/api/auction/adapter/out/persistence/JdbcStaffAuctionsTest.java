package com.liveauctions.api.auction.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.auction.application.port.in.StaffAuction;
import com.liveauctions.api.auction.application.port.out.StaffAuctions;
import com.liveauctions.api.auction.domain.AuctionOutcome;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.payment.domain.PaymentStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * GPW-146, criterion 2, against PostgreSQL in Docker. Other tests share this database: these auctions are
 * from tomorrow, so they come first, and each test undoes its own at the end.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class JdbcStaffAuctionsTest {

    private static final String CLOSES_AT = "2027-01-04T15:00:00Z";

    @Autowired
    private StaffAuctions auctions;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID ana;
    private UUID luis;

    @BeforeEach
    void twoPeople() {
        ana = user("Ana");
        luis = user("Luis");
    }

    private UUID user(String name) {
        return jdbc.queryForObject("""
                insert into users (email, password_hash, display_name, city)
                values (lower(?) || '@staff-view.test', 'not-a-real-hash', ?, 'Quito') returning id
                """, UUID.class, name, name);
    }

    private UUID auction(String title, String status, String outcome, int minutesAgo) {
        return jdbc.queryForObject("""
                with item as (insert into items (seller_id, title, category, starting_price)
                              values (?, ?, 'CAMERAS', 100) returning id)
                insert into auctions (item_id, status, outcome, current_price, minimum_raise, closes_at, created_at)
                select id, ?, ?, 125.50, 5, ?::timestamptz, now() + interval '1 day' - make_interval(mins => ?) from item
                returning id
                """, UUID.class, ana, title, status, outcome, CLOSES_AT, minutesAgo);
    }

    /** Luis leads the auction with his only bid. */
    private UUID bid(UUID auction, String status) {
        jdbc.update("update auctions set leader_id = ?, bid_count = 1 where id = ?", luis, auction);
        return jdbc.queryForObject("""
                insert into bids (auction_id, user_id, amount, status, idempotency_key)
                values (?, ?, 125.50, ?, 'key-1') returning id
                """, UUID.class, auction, luis, status);
    }

    @Test
    void readsEveryAuctionNewestFirstWithItsPeopleAndItsLatestPayment() {
        UUID unsold = auction("Nobody bid", "CLOSED", "CLOSED_WITHOUT_SALE", 30);
        UUID won = auction("Won by Luis", "CLOSED", "PENDING", 20);
        UUID open = auction("Luis leads", "OPEN", "PENDING", 10);
        bid(open, "ACCEPTED");
        UUID winningBid = bid(won, "WON");
        jdbc.update("update auctions set winner_bid_id = ? where id = ?", winningBid, won);
        jdbc.update("""
                insert into payment_attempts (id, bid_id, attempt_number, status, amount, currency)
                values (gen_random_uuid(), ?, 1, 'FAILED', 125.50, 'usd'),
                       (gen_random_uuid(), ?, 2, 'SUCCEEDED', 125.50, 'usd')
                """, winningBid, winningBid);

        BigDecimal price = new BigDecimal("125.50");
        Instant closesAt = Instant.parse(CLOSES_AT);
        assertThat(auctions.newestFirst(0, 3)).containsExactly(
                // Leading an open auction is not winning it.
                new StaffAuction(open, "Luis leads", AuctionStatus.OPEN, AuctionOutcome.PENDING, price, 1, closesAt,
                        "Ana", "ana@staff-view.test", null, null, null),
                new StaffAuction(won, "Won by Luis", AuctionStatus.CLOSED, AuctionOutcome.PENDING, price, 1, closesAt,
                        "Ana", "ana@staff-view.test", "Luis", "luis@staff-view.test", PaymentStatus.SUCCEEDED),
                new StaffAuction(unsold, "Nobody bid", AuctionStatus.CLOSED, AuctionOutcome.CLOSED_WITHOUT_SALE, price, 0,
                        closesAt, "Ana", "ana@staff-view.test", null, null, null));
    }

    @Test
    void startsAtTheOffsetAndStopsAtTheLimit() {
        for (int minutesAgo = 1; minutesAgo <= 4; minutesAgo++) {
            auction("Auction " + minutesAgo, "OPEN", "PENDING", minutesAgo);
        }

        assertThat(auctions.newestFirst(1, 2)).extracting(StaffAuction::title)
                .containsExactly("Auction 2", "Auction 3");
    }
}
