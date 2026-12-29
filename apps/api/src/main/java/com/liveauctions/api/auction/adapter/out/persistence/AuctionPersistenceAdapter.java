package com.liveauctions.api.auction.adapter.out.persistence;

import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.NewAuction;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Outbound adapter: implements the AuctionRepository port with JPA and PostgreSQL. */
@Component
class AuctionPersistenceAdapter implements AuctionRepository {

    private final AuctionJpaRepository auctions;
    private final UserJpaRepository users;
    private final Clock clock;

    AuctionPersistenceAdapter(AuctionJpaRepository auctions, UserJpaRepository users, Clock clock) {
        this.auctions = auctions;
        this.users = users;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Auction> search(AuctionFilter filter) {
        return auctions.search(filter.status(), filter.category(), likePattern(filter.q()))
                .stream()
                .map(AuctionEntity::toDomain)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Auction> findById(UUID id) {
        return auctions.findWithItemAndSeller(id).map(AuctionEntity::toDomain);
    }

    @Override
    @Transactional
    public Auction create(UUID sellerId, NewAuction newAuction, String idempotencyKey, String fingerprint) {
        UserEntity seller = users.findById(sellerId)
                .orElseThrow(() -> new IllegalStateException("Unknown seller " + sellerId));
        // PostgreSQL keeps microseconds, so the value returned now matches the one read later.
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        ItemEntity item = new ItemEntity(seller, newAuction, now, idempotencyKey, fingerprint);
        return auctions.save(AuctionEntity.open(item, newAuction, now)).toDomain();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<KeyedAuction> lockSellerAndFindByKey(UUID sellerId, String idempotencyKey) {
        users.lockById(sellerId);
        return auctions.findBySellerKey(sellerId, idempotencyKey)
                .map(auction -> new KeyedAuction(auction.toDomain(), auction.getRequestFingerprint()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> findDueIds(Instant now, int limit) {
        return auctions.findDueIds(AuctionStatus.OPEN, now, Limit.of(limit));
    }

    /** Builds a case-insensitive LIKE pattern; %, _ and ! typed by the user are matched literally. */
    static String likePattern(String q) {
        if (q == null) {
            return null;
        }
        String escaped = q.toLowerCase(Locale.ROOT)
                .replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
        return "%" + escaped + "%";
    }
}