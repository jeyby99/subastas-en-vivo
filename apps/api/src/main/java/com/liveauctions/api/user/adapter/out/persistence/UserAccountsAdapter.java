package com.liveauctions.api.user.adapter.out.persistence;

import com.liveauctions.api.user.application.port.out.StoredCredentials;
import com.liveauctions.api.user.application.port.out.UserAccounts;
import com.liveauctions.api.user.domain.EmailTakenException;
import com.liveauctions.api.user.domain.Registration;
import com.liveauctions.api.user.domain.Role;
import com.liveauctions.api.user.domain.UserAccount;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Keeps users in PostgreSQL through JPA. */
@Component
class UserAccountsAdapter implements UserAccounts {

    private final UserAccountJpaRepository users;

    UserAccountsAdapter(UserAccountJpaRepository users) {
        this.users = users;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean emailExists(String email) {
        return users.existsByEmail(email);
    }

    @Override
    @Transactional
    public UserAccount create(Registration registration, String passwordHash, Set<Role> roles) {
        try {
            return users.saveAndFlush(new UserAccountEntity(registration, passwordHash, roles)).toDomain();
        } catch (DataIntegrityViolationException e) {
            // Two sign-ups with the same email at the same time: the UNIQUE constraint stops the second one.
            throw new EmailTakenException();
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StoredCredentials> findCredentials(String email) {
        return users.findByEmail(email)
                .map(user -> new StoredCredentials(user.toDomain(), user.getPasswordHash()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UserAccount> findById(UUID id) {
        return users.findById(id).map(UserAccountEntity::toDomain);
    }
}