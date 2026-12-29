package com.liveauctions.api.auction.adapter.out.persistence;

import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Category;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;

interface AuctionJpaRepository extends JpaRepository<AuctionEntity, UUID> {

    /** One query loads auctions, items and sellers together (no N+1). A null filter means "any". */
    @Query("""
            select a from AuctionEntity a
            join fetch a.item i
            join fetch i.seller
            left join fetch a.leader
            where (:status is null or a.status = :status)
              and (:category is null or i.category = :category)
              and (:pattern is null
                   or lower(i.title) like :pattern escape '!'
                   or lower(i.description) like :pattern escape '!')
            order by a.closesAt asc
            """)
    List<AuctionEntity> search(@Param("status") AuctionStatus status,
                               @Param("category") Category category,
                               @Param("pattern") String pattern);

    @Query("""
            select a from AuctionEntity a
            join fetch a.item i
            join fetch i.seller
            left join fetch a.leader
            where a.id = :id
            """)
    Optional<AuctionEntity> findWithItemAndSeller(@Param("id") UUID id);

    /** The auction a seller published with one Idempotency-Key (GPW-229); the unique key allows only one. */
    @Query("""
            select a from AuctionEntity a
            join fetch a.item i
            join fetch i.seller s
            left join fetch a.leader
            where s.id = :sellerId and i.idempotencyKey = :key
            """)
    Optional<AuctionEntity> findBySellerKey(@Param("sellerId") UUID sellerId, @Param("key") String key);

    /** Ids of OPEN auctions due to close, oldest first; the (status, closes_at) index serves it. */
    @Query("""
            select a.id from AuctionEntity a
            where a.status = :status and a.closesAt <= :now
            order by a.closesAt asc
            """)
    List<UUID> findDueIds(@Param("status") AuctionStatus status, @Param("now") Instant now, Limit limit);

    /**
     * SELECT ... FOR UPDATE on the auction row only (no join fetch, so items and users stay unlocked).
     * A second buyer waits here until the first transaction ends (ADR-0002).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AuctionEntity a where a.id = :id")
    Optional<AuctionEntity> lockById(@Param("id") UUID id);
}