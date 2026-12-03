package com.liveauctions.api.user.adapter.out.persistence;

import com.liveauctions.api.user.domain.Registration;
import com.liveauctions.api.user.domain.Role;
import com.liveauctions.api.user.domain.UserAccount;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * A row of "users" with its roles. The auction feature maps the same table with only the seller's
 * public columns; created_at is filled by the database default.
 */
@Entity
@Table(name = "users")
class UserAccountEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true, length = 254)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(name = "display_name", nullable = false, length = 60)
    private String displayName;

    @Column(nullable = false, length = 60)
    private String city;

    @Column(name = "card_verified", nullable = false)
    private boolean cardVerified;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_roles", joinColumns = @JoinColumn(name = "user_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 10)
    private Set<Role> roles = new HashSet<>();

    protected UserAccountEntity() {
        // required by JPA
    }

    UserAccountEntity(Registration registration, String passwordHash, Set<Role> roles) {
        this.email = registration.email();
        this.passwordHash = passwordHash;
        this.displayName = registration.displayName();
        this.city = registration.city();
        this.roles = new HashSet<>(roles);
    }

    String getPasswordHash() {
        return passwordHash;
    }

    UserAccount toDomain() {
        return new UserAccount(id, email, displayName, city, roles, cardVerified);
    }
}