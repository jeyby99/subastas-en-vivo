package com.liveauctions.api.auction.adapter.out.persistence;

import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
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
import java.util.UUID;

/** Row of "items": the thing being sold. */
@Entity
@Table(name = "items")
class ItemEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "seller_id")
    private UserEntity seller;

    @Column(nullable = false, length = 120)
    private String title;

    @Column(nullable = false, length = 2000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Category category;

    @Column(name = "image_url", length = 500)
    private String imageUrl;

    @Column(name = "starting_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal startingPrice;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** Idempotency-Key of the publish request and the fingerprint of its data (GPW-229); both may be null. */
    @Column(name = "idempotency_key", length = 100)
    private String idempotencyKey;

    @Column(name = "request_fingerprint", length = 64)
    private String requestFingerprint;

    protected ItemEntity() {
        // required by JPA
    }

    ItemEntity(UserEntity seller, NewAuction newAuction, Instant now, String idempotencyKey, String fingerprint) {
        this.idempotencyKey = idempotencyKey;
        this.requestFingerprint = fingerprint;
        this.seller = seller;
        this.title = newAuction.title();
        this.description = newAuction.description();
        this.category = newAuction.category();
        this.imageUrl = newAuction.imageUrl();
        this.startingPrice = newAuction.startingPrice();
        this.createdAt = now;
    }

    String getRequestFingerprint() {
        return requestFingerprint;
    }

    UserEntity getSeller() {
        return seller;
    }

    String getTitle() {
        return title;
    }

    String getDescription() {
        return description;
    }

    Category getCategory() {
        return category;
    }

    String getImageUrl() {
        return imageUrl;
    }

    BigDecimal getStartingPrice() {
        return startingPrice;
    }
}