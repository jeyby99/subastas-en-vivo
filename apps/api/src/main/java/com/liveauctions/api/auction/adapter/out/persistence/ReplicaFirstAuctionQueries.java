package com.liveauctions.api.auction.adapter.out.persistence;

import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.application.port.in.BidFilter;
import com.liveauctions.api.auction.application.port.out.AuctionQueries;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.shared.web.ReadSources;
import com.liveauctions.api.shared.web.ReadSources.Source;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The query side of ADR-0007: it reads the replica, and the primary when there is no replica
 * ({@code app.read-datasource.url} is empty) or it does not answer.
 *
 * <p>The connections to the replica are private to this class on purpose. As a {@code DataSource} bean they
 * would replace the one that Spring Boot creates for the primary, and a stopped replica would turn
 * {@code /actuator/health} DOWN.
 */
@Component
class ReplicaFirstAuctionQueries implements AuctionQueries {

    private static final Logger log = LoggerFactory.getLogger(ReplicaFirstAuctionQueries.class);
    /** To connect and to answer: a replica that does not answer delays a query 2 seconds at most. */
    private static final Duration PATIENCE = Duration.ofSeconds(1);
    private static final Duration PAUSE = Duration.ofSeconds(30);

    private final AuctionQueryAdapter primary;
    private final ReadSources sources;
    private final Clock clock;
    private final HikariDataSource connections;
    private final AuctionQueries replica;
    /** After a failure every query goes to the primary until this moment. */
    private volatile Instant retryAt = Instant.MIN;

    ReplicaFirstAuctionQueries(AuctionQueryAdapter primary, ReadSources sources, Clock clock,
                               @Value("${app.read-datasource.url:}") String url,
                               @Value("${spring.datasource.username:}") String username,
                               @Value("${spring.datasource.password:}") String password) {
        this.primary = primary;
        this.sources = sources;
        this.clock = clock;
        connections = url.isBlank() ? null : connect(url, username, password);
        replica = connections == null ? null : new ReplicaAuctionQueries(new JdbcTemplate(connections));
    }

    @Override
    public List<Auction> search(AuctionFilter filter) {
        return read(queries -> queries.search(filter));
    }

    /** An auction published a moment ago may not be on the replica yet, so the primary decides that it does not exist. */
    @Override
    public Optional<Auction> findById(UUID id) {
        Optional<Auction> found = read(queries -> queries.findById(id));
        return found.isPresent() || replica == null ? found : fromPrimary(queries -> queries.findById(id));
    }

    @Override
    public List<Bid> history(UUID auctionId) {
        return read(queries -> queries.history(auctionId));
    }

    @Override
    public List<Bid> latestBids(Set<UUID> auctionIds, BidFilter filter) {
        return read(queries -> queries.latestBids(auctionIds, filter));
    }

    private <T> T read(Function<AuctionQueries, T> query) {
        if (replica != null && !clock.instant().isBefore(retryAt)) {
            try {
                T answer = query.apply(replica);
                sources.answeredBy(Source.REPLICA);
                return answer;
            } catch (DataAccessException e) {
                retryAt = clock.instant().plus(PAUSE);
                log.warn("The read replica does not answer. The queries use the primary for {} seconds: {}",
                        PAUSE.toSeconds(), e.getMostSpecificCause().toString());
            }
        }
        return fromPrimary(query);
    }

    private <T> T fromPrimary(Function<AuctionQueries, T> query) {
        T answer = query.apply(primary);
        sources.answeredBy(Source.PRIMARY);
        return answer;
    }

    /** A replica has the same user as its primary. */
    private static HikariDataSource connect(String url, String username, String password) {
        HikariConfig config = new HikariConfig();
        config.setPoolName("read-replica");
        config.setJdbcUrl(url);
        config.setUsername(username);
        config.setPassword(password);
        config.setReadOnly(true);
        config.setInitializationFailTimeout(-1); // the API starts also when the replica is down
        config.setConnectionTimeout(PATIENCE.toMillis());
        config.setValidationTimeout(PATIENCE.toMillis() / 2);
        // As text: the PostgreSQL driver ignores a number without a warning, and then it waits for ever.
        config.addDataSourceProperty("connectTimeout", String.valueOf(PATIENCE.toSeconds()));
        config.addDataSourceProperty("socketTimeout", String.valueOf(PATIENCE.toSeconds()));
        return new HikariDataSource(config);
    }

    @PreDestroy
    void close() {
        if (connections != null) {
            connections.close();
        }
    }
}
