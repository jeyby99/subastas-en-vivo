package com.liveauctions.api.auction.adapter.out.persistence;

import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.auction.domain.Seller;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** Row of "auctions". The "outcome" column keeps its database default (PENDING) until closing (M4). */
@Entity
@Table(name = "auctions")
class AuctionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false, cascade = CascadeType.PERSIST)
    @JoinColumn(name = "item_id")
    private ItemEntity item;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private AuctionStatus status;

    @Column(name = "current_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal currentPrice;

    @Column(name = "minimum_raise", nullable = false, precision = 12, scale = 2)
    private BigDecimal minimumRaise;

    @Column(name = "bid_count", nullable = false)
    private int bidCount;

    @Column(name = "leader_id")
    private UUID leaderId;

    @Column(name = "winner_bid_id")
    private UUID winnerBidId;

    @Column(name = "closes_at", nullable = false)
    private Instant closesAt;

    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected AuctionEntity() {
        // required by JPA
    }

    /** A new auction opens at once at its starting price (OpenAPI createAuction). */
    static AuctionEntity open(ItemEntity item, NewAuction newAuction, Instant now) {
        AuctionEntity auction = new AuctionEntity();
        auction.item = item;
        auction.status = AuctionStatus.OPEN;
        auction.currentPrice = item.getStartingPrice();
        auction.minimumRaise = NewAuction.MINIMUM_RAISE;
        auction.bidCount = 0;
         // PostgreSQL keeps microseconds; store the same value that will be read back later.
        auction.closesAt = newAuction.closesAt().truncatedTo(ChronoUnit.MICROS);
        auction.version = 1;
        auction.createdAt = now;
        return auction;
    }

    /** Translates the row into the domain record. Call it inside the transaction. */
    Auction toDomain() {
        UserEntity seller = item.getSeller();
        return new Auction(
                id,
                new Seller(seller.getId(), seller.getDisplayName(), seller.getCity()),
                item.getTitle(),
                item.getDescription(),
                item.getCategory(),
                item.getImageUrl(),
                item.getStartingPrice(),
                currentPrice,
                minimumRaise,
                bidCount,
                leaderId,
                winnerBidId,
                status,
                closesAt,
                version,
                createdAt);
    }

        /** A bid was accepted: new price, one more bid, new leader and a new version for the clients. */
    void applyBid(UUID bidderId, BigDecimal amount) {
        currentPrice = amount;
        bidCount++;
        leaderId = bidderId;
        version++;
    }
}