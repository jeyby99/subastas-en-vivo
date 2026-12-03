package com.liveauctions.api.auction.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

/** The columns of "users" that auctions need: the seller's public data. Accounts are GPW-95. */
@Entity
@Table(name = "users")
class UserEntity {

    @Id
    private UUID id;

    @Column(name = "display_name", nullable = false, length = 60)
    private String displayName;

    @Column(nullable = false, length = 60)
    private String city;

    protected UserEntity() {
        // required by JPA
    }

    UUID getId() {
        return id;
    }

    String getDisplayName() {
        return displayName;
    }

    String getCity() {
        return city;
    }
}