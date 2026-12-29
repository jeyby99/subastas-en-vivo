package com.liveauctions.api.auction.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.application.port.out.AuctionQueries;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/** Runs the command and query adapters against PostgreSQL 17 in Docker, with the Flyway V1 schema applied. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AuctionPersistenceAdapterTest {

    @Autowired
    private AuctionRepository auctions;

    @Autowired
    private AuctionQueries queries;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID seller;
    private String tag;

    @BeforeEach
    void createSeller() {
        seller = UUID.randomUUID();
        tag = "t" + seller.toString().substring(0, 8);
        jdbc.update("""
                insert into users (id, email, password_hash, display_name, city)
                values (?, ?, 'not-a-real-hash', 'Ana Seller', 'Quito')
                """, seller, tag + "@test.local");
    }

    private Auction publish(String title, Category category, long closesInHours) {
        return auctions.create(seller, new NewAuction(title + " " + tag, "Good condition", category,
                new BigDecimal("120"), Instant.now().plus(closesInHours, ChronoUnit.HOURS), null));
    }

    @Test
    void savesAnOpenAuctionAndReadsItBackWithItsSeller() {
        Auction saved = publish("Vintage camera", Category.CAMERAS, 2);

        Auction read = auctions.findById(saved.id()).orElseThrow();

        assertThat(read).isEqualTo(saved);
        assertThat(read.seller().name()).isEqualTo("Ana Seller");
        assertThat(read.seller().city()).isEqualTo("Quito");
        assertThat(read.status()).isEqualTo(AuctionStatus.OPEN);
        assertThat(read.currentPrice()).isEqualByComparingTo("120.00");
        assertThat(read.version()).isEqualTo(1);
    }

    @Test
    void filtersByCategoryAndTextAndListsTheSoonestClosingFirst() {
        Auction camera = publish("Vintage camera", Category.CAMERAS, 5);
        Auction guitar = publish("Acoustic guitar", Category.MUSIC, 1);

        List<Auction> byTag = queries.search(new AuctionFilter(null, null, tag));
        List<Auction> music = queries.search(new AuctionFilter(null, Category.MUSIC, tag));
        List<Auction> byWord = queries.search(new AuctionFilter(AuctionStatus.OPEN, null, "GUITAR " + tag));

        assertThat(byTag).extracting(Auction::id).containsExactly(guitar.id(), camera.id());
        assertThat(music).extracting(Auction::id).containsExactly(guitar.id());
        assertThat(byWord).extracting(Auction::id).containsExactly(guitar.id());
    }

    @Test
    void treatsLikeWildcardsTypedByTheUserAsPlainText() {
        publish("Vintage camera", Category.CAMERAS, 2);

        assertThat(queries.search(new AuctionFilter(null, null, tag + "%"))).isEmpty();
        assertThat(queries.search(new AuctionFilter(null, null, "_" + tag.substring(1)))).isEmpty();
    }

    /** GPW-120, OWASP A05: the search text is a bound parameter, never part of the SQL. */
    @Test
    void treatsSqlTypedByTheUserAsPlainText() {
        publish("Vintage camera", Category.CAMERAS, 2);

        assertThat(queries.search(new AuctionFilter(null, null, "' or '1'='1"))).isEmpty();
        assertThat(queries.search(new AuctionFilter(null, null, "'; drop table auctions; --"))).isEmpty();
        assertThat(queries.search(new AuctionFilter(null, null, tag))).hasSize(1);
    }
}