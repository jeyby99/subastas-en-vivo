package com.liveauctions.api.user.application.port.out;

import com.liveauctions.api.user.domain.Registration;
import com.liveauctions.api.user.domain.Role;
import com.liveauctions.api.user.domain.UserAccount;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Where users are kept. The persistence adapter implements it with PostgreSQL. */
public interface UserAccounts {

    boolean emailExists(String email);

    UserAccount create(Registration registration, String passwordHash, Set<Role> roles);

    Optional<StoredCredentials> findCredentials(String email);

    Optional<UserAccount> findById(UUID id);
}