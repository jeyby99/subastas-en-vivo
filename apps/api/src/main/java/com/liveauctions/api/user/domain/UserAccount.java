package com.liveauctions.api.user.domain;

import java.util.Set;
import java.util.UUID;

/** A registered user. It never carries the password or its hash. */
public record UserAccount(UUID id, String email, String displayName, String city, Set<Role> roles,
        boolean cardVerified) {

    public UserAccount {
        roles = Set.copyOf(roles);
    }
}