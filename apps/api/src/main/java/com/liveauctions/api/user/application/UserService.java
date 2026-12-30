package com.liveauctions.api.user.application;

import com.liveauctions.api.user.application.port.in.CurrentUserUseCase;
import com.liveauctions.api.user.application.port.in.LoginUseCase;
import com.liveauctions.api.user.application.port.in.RegisterUseCase;
import com.liveauctions.api.user.application.port.in.Session;
import com.liveauctions.api.user.application.port.out.PasswordHasher;
import com.liveauctions.api.user.application.port.out.PendingPayments;
import com.liveauctions.api.user.application.port.out.StoredCredentials;
import com.liveauctions.api.user.application.port.out.TokenIssuer;
import com.liveauctions.api.user.application.port.out.UserAccounts;
import com.liveauctions.api.user.domain.Credentials;
import com.liveauctions.api.user.domain.EmailTakenException;
import com.liveauctions.api.user.domain.InvalidCredentialsException;
import com.liveauctions.api.user.domain.PendingPayment;
import com.liveauctions.api.user.domain.Registration;
import com.liveauctions.api.user.domain.Role;
import com.liveauctions.api.user.domain.UnknownUserException;
import com.liveauctions.api.user.domain.UserAccount;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import com.liveauctions.api.user.application.port.out.LoginAttempts;
import com.liveauctions.api.user.domain.TooManyLoginAttemptsException;
import java.util.Optional;

/** Sign-up, sign-in and "who am I". Plain Java: the adapters plug in the database, BCrypt and JWT. */
public class UserService implements RegisterUseCase, LoginUseCase, CurrentUserUseCase {

    private static final Set<Role> NEW_ACCOUNT_ROLES = Set.of(Role.BUYER, Role.SELLER);

    private final UserAccounts accounts;
    private final PasswordHasher passwords;
    private final TokenIssuer tokens;
    private final LoginAttempts attempts;
    private final PendingPayments pendingPayments;

    public UserService(UserAccounts accounts, PasswordHasher passwords, TokenIssuer tokens,
            LoginAttempts attempts, PendingPayments pendingPayments) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.tokens = tokens;
        this.attempts = attempts;
        this.pendingPayments = pendingPayments;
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
        String email = credentials.email();
        if (attempts.isBlocked(email)) {
            throw new TooManyLoginAttemptsException();
        }
        Optional<StoredCredentials> stored = accounts.findCredentials(email)
                .filter(found -> passwords.matches(credentials.password(), found.passwordHash()));
        if (stored.isEmpty()) {
            attempts.recordFailure(email);
            throw new InvalidCredentialsException();
        }
        attempts.reset(email);
        UserAccount account = stored.get().account();
        return new Session(tokens.issue(account), account);
    }

    @Override
    public UserAccount current(UUID userId) {
        return accounts.findById(userId).orElseThrow(() -> new UnknownUserException(userId));
    }

    @Override
    public List<PendingPayment> pendingPayments(UUID userId) {
        return pendingPayments.of(userId);
    }
}