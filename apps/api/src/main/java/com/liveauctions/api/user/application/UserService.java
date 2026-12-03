package com.liveauctions.api.user.application;

import com.liveauctions.api.user.application.port.in.CurrentUserUseCase;
import com.liveauctions.api.user.application.port.in.LoginUseCase;
import com.liveauctions.api.user.application.port.in.RegisterUseCase;
import com.liveauctions.api.user.application.port.in.Session;
import com.liveauctions.api.user.application.port.out.PasswordHasher;
import com.liveauctions.api.user.application.port.out.StoredCredentials;
import com.liveauctions.api.user.application.port.out.TokenIssuer;
import com.liveauctions.api.user.application.port.out.UserAccounts;
import com.liveauctions.api.user.domain.Credentials;
import com.liveauctions.api.user.domain.EmailTakenException;
import com.liveauctions.api.user.domain.InvalidCredentialsException;
import com.liveauctions.api.user.domain.Registration;
import com.liveauctions.api.user.domain.Role;
import com.liveauctions.api.user.domain.UnknownUserException;
import com.liveauctions.api.user.domain.UserAccount;
import java.util.Set;
import java.util.UUID;

/** Sign-up, sign-in and "who am I". Plain Java: the adapters plug in the database, BCrypt and JWT. */
public class UserService implements RegisterUseCase, LoginUseCase, CurrentUserUseCase {

    private static final Set<Role> NEW_ACCOUNT_ROLES = Set.of(Role.BUYER, Role.SELLER);

    private final UserAccounts accounts;
    private final PasswordHasher passwords;
    private final TokenIssuer tokens;

    public UserService(UserAccounts accounts, PasswordHasher passwords, TokenIssuer tokens) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.tokens = tokens;
    }

    @Override
    public Session register(Registration registration) {
        if (accounts.emailExists(registration.email())) {
            throw new EmailTakenException();
        }
        UserAccount account = accounts.create(registration, passwords.hash(registration.password()),
                NEW_ACCOUNT_ROLES);
        return new Session(tokens.issue(account), account);
    }

    @Override
    public Session login(Credentials credentials) {
        StoredCredentials stored = accounts.findCredentials(credentials.email())
                .filter(found -> passwords.matches(credentials.password(), found.passwordHash()))
                .orElseThrow(InvalidCredentialsException::new);
        return new Session(tokens.issue(stored.account()), stored.account());
    }

    @Override
    public UserAccount current(UUID userId) {
        return accounts.findById(userId).orElseThrow(() -> new UnknownUserException(userId));
    }
}