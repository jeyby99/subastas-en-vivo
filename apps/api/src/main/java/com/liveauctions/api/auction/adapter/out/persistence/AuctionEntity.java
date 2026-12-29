package com.liveauctions.api.auction.adapter.out.persistence;

import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionOutcome;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.auction.domain.Seller;
import com.liveauctions.api.auction.domain.Winner;
import com.liveauctions.api.payment.domain.PaymentStatus;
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
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import org.hibernate.annotations.Formula;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** Row of "auctions". "outcome" is PENDING while open and set when the auction closes (GPW-130). */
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

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AuctionOutcome outcome;

    /**
     * Read-only: status of the latest payment attempt of the winning bid (GPW-133), or null when the
     * auction has no attempt. Payments writes it; this entity only reads it.
     */
    @Formula("""
            (select p.status from payment_attempts p
             where p.bid_id = winner_bid_id
             order by p.attempt_number desc
             limit 1)""")
    private String paymentStatus;

    @Column(name = "current_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal currentPrice;

    @Column(name = "minimum_raise", nullable = false, precision = 12, scale = 2)
    private BigDecimal minimumRaise;

    @Column(name = "bid_count", nullable = false)
    private int bidCount;

    @Column(name = "leader_id")
    private UUID leaderId;

    /** Read-only view of leader_id, for the winner's display name once the auction is closed. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "leader_id", insertable = false, updatable = false)
    private UserEntity leader;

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
        auction.outcome = AuctionOutcome.PENDING;
        auction.currentPrice = item.getStartingPrice();
        auction.minimumRaise = NewAuction.MINIMUM_RAISE;
        auction.bidCount = 0;
         // PostgreSQL keeps microseconds; store the same value that will be read back later.
        auction.closesAt = newAuction.closesAt().truncatedTo(ChronoUnit.MICROS);
        auction.version = 1;
        auction.createdAt = now;
        return auction;
    }

    String getRequestFingerprint() {
        return item.getRequestFingerprint();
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
                outcome,
                winner(),
                paymentStatus == null ? null : PaymentStatus.valueOf(paymentStatus),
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

    /**
     * The auction closes (GPW-130): it takes no more bids, records the winning bid (null with no bids)
     * and its outcome, and gets a new version for the clients.
     */
    void close(UUID winningBidId, AuctionOutcome closedOutcome) {
        status = AuctionStatus.CLOSED;
        outcome = closedOutcome;
        winnerBidId = winningBidId;
        version++;
    }

    /** The winner is the leader of a closed auction with a winning bid (GPW-131). */
    private Winner winner() {
        if (status != AuctionStatus.CLOSED || winnerBidId == null || leader == null) {
            return null;
        }
        return new Winner(leader.getId(), leader.getDisplayName());
    }
}
