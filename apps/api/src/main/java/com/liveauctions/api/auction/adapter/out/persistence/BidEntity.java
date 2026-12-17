package com.liveauctions.api.auction.adapter.out.persistence;

import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.BidStatus;
import com.liveauctions.api.auction.domain.NewBid;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** Row of "bids". UNIQUE (auction_id, user_id, idempotency_key) lives in the V1 migration. */
@Entity
@Table(name = "bids")
class BidEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "auction_id", nullable = false)
    private UUID auctionId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private UserEntity bidder;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private BidStatus status;

    @Column(name = "idempotency_key", nullable = false, length = 100)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected BidEntity() {
        // required by JPA
    }

    static BidEntity accepted(UUID auctionId, UserEntity bidder, NewBid newBid, Instant now) {
        BidEntity bid = new BidEntity();
        bid.auctionId = auctionId;
        bid.bidder = bidder;
        bid.amount = newBid.amount();
        bid.status = BidStatus.ACCEPTED;
        bid.idempotencyKey = newBid.idempotencyKey();
        // PostgreSQL keeps microseconds; store the same value that will be read back later.
        bid.createdAt = now.truncatedTo(ChronoUnit.MICROS);
        return bid;
    }

    void outbid() {
        status = BidStatus.OUTBID;
    }

    boolean isAccepted() {
        return status == BidStatus.ACCEPTED;
    }

    /** The leading bid when the auction closes: the single winner (GPW-131). */
    void win() {
        status = BidStatus.WON;
    }

    /** Any other bid when the auction closes. */
    void lose() {
        status = BidStatus.LOST;
    }

    UUID getId() {
        return id;
    }

    /** Translates the row into the domain record. Call it inside the transaction. */
    Bid toDomain() {
        return new Bid(id, auctionId, bidder.getId(), bidder.getDisplayName(), amount, status,
                idempotencyKey, createdAt);
    }
}