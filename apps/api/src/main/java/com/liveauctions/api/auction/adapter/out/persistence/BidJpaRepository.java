package com.liveauctions.api.auction.adapter.out.persistence;

import com.liveauctions.api.auction.domain.BidStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface BidJpaRepository extends JpaRepository<BidEntity, UUID> {

    @Query("""
            select b from BidEntity b
            join fetch b.bidder
            where b.auctionId = :auctionId
              and b.bidder.id = :bidderId
              and b.idempotencyKey = :key
            """)
    Optional<BidEntity> findRetry(@Param("auctionId") UUID auctionId,
                                  @Param("bidderId") UUID bidderId,
                                  @Param("key") String key);

    /** The current leading bid; Spring Data writes the query from the method name. */
    Optional<BidEntity> findFirstByAuctionIdAndStatus(UUID auctionId, BidStatus status);

    /** Every bid of an auction, to settle them when it closes (GPW-131). */
    List<BidEntity> findByAuctionId(UUID auctionId);

    @Query("""
            select b from BidEntity b
            join fetch b.bidder
            where b.auctionId = :auctionId
            order by b.createdAt desc
            """)
    List<BidEntity> history(@Param("auctionId") UUID auctionId);
}