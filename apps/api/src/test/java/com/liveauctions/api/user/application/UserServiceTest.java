package com.liveauctions.api.user.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.liveauctions.api.user.application.port.in.Session;
import com.liveauctions.api.user.application.port.out.PasswordHasher;
import com.liveauctions.api.user.application.port.out.StoredCredentials;
import com.liveauctions.api.user.application.port.out.UserAccounts;
import com.liveauctions.api.user.domain.Credentials;
import com.liveauctions.api.user.domain.EmailTakenException;
import com.liveauctions.api.user.domain.InvalidCredentialsException;
import com.liveauctions.api.user.domain.Registration;
import com.liveauctions.api.user.domain.Role;
import com.liveauctions.api.user.domain.UnknownUserException;
import com.liveauctions.api.user.domain.UserAccount;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import com.liveauctions.api.user.application.port.out.LoginAttempts;
import com.liveauctions.api.user.domain.TooManyLoginAttemptsException;

/** The use cases with in-memory fakes instead of PostgreSQL, BCrypt and JWT. */
class UserServiceTest {

    private final InMemoryAccounts accounts = new InMemoryAccounts();
    private final UserService service = new UserService(accounts, new FakeHasher(),
        account -> "token-for-" + account.id(), new CountingAttempts(), userId -> List.of());

    private static Registration registration(String email) {
        return new Registration("Ana", email, "secret-123", "Quito");
    }

    @Test
    void registersABuyerAndSellerWithAHashedPasswordAndSignsThemIn() {
        Session session = service.register(registration("Ana@Mail.com"));

        assertThat(session.user().email()).isEqualTo("ana@mail.com");
        assertThat(session.user().roles()).containsExactlyInAnyOrder(Role.BUYER, Role.SELLER);
        assertThat(session.user().cardVerified()).isFalse();
        assertThat(session.token()).isEqualTo("token-for-" + session.user().id());
        assertThat(accounts.findCredentials("ana@mail.com").orElseThrow().passwordHash())
                .isEqualTo("hashed:secret-123");
    }

    @Test
    void rejectsAnEmailThatIsAlreadyTakenWhateverItsCase() {
        service.register(registration("ana@mail.com"));

        assertThatThrownBy(() -> service.register(registration("ANA@mail.com")))
                .isInstanceOf(EmailTakenException.class);
    }

    @Test
    void signsInWithTheRightPassword() {
        UserAccount ana = service.register(registration("ana@mail.com")).user();

        Session session = service.login(new Credentials("ANA@mail.com", "secret-123"));

        assertThat(session.user().id()).isEqualTo(ana.id());
        assertThat(session.token()).isEqualTo("token-for-" + ana.id());
    }

    @Test
    void answersTheSameErrorForAWrongPasswordAndForAnUnknownEmail() {
        service.register(registration("ana@mail.com"));

        assertThatThrownBy(() -> service.login(new Credentials("ana@mail.com", "wrong-password")))
                .isInstanceOf(InvalidCredentialsException.class);
        assertThatThrownBy(() -> service.login(new Credentials("nobody@mail.com", "secret-123")))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void returnsTheCurrentUserAndFailsWhenItNoLongerExists() {
        UserAccount ana = service.register(registration("ana@mail.com")).user();

        assertThat(service.current(ana.id())).isEqualTo(ana);
        assertThatThrownBy(() -> service.current(UUID.randomUUID()))
                .isInstanceOf(UnknownUserException.class);
    }

    @Test
    void blocksTheEmailAfterFiveFailedSignInsEvenWithTheRightPassword() {
        service.register(registration("ana@mail.com"));
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> service.login(new Credentials("ana@mail.com", "wrong-password")))
                    .isInstanceOf(InvalidCredentialsException.class);
        }

        assertThatThrownBy(() -> service.login(new Credentials("ana@mail.com", "secret-123")))
                .isInstanceOf(TooManyLoginAttemptsException.class);
    }

    /** "Hash" that is easy to read in a test. Never use this outside tests. */
    private static final class FakeHasher implements PasswordHasher {

        @Override
        public String hash(String rawPassword) {
            return "hashed:" + rawPassword;
        }

        @Override
        public boolean matches(String rawPassword, String passwordHash) {
            return passwordHash.equals("hashed:" + rawPassword);
        }
    }

    private static final class InMemoryAccounts implements UserAccounts {

        private final Map<String, StoredCredentials> byEmail = new HashMap<>();

        @Override
        public boolean emailExists(String email) {
            return byEmail.containsKey(email);
        }

        @Override
        public UserAccount create(Registration registration, String passwordHash, Set<Role> roles) {
            UserAccount account = new UserAccount(UUID.randomUUID(), registration.email(),
                    registration.displayName(), registration.city(), roles, false);
            byEmail.put(account.email(), new StoredCredentials(account, passwordHash));
            return account;
        }

        @Override
        public Optional<StoredCredentials> findCredentials(String email) {
            return Optional.ofNullable(byEmail.get(email));
        }

        @Override
        public Optional<UserAccount> findById(UUID id) {
            return byEmail.values().stream()
                    .map(StoredCredentials::account)
                    .filter(account -> account.id().equals(id))
                    .findFirst();
        }
    }

    private static final class CountingAttempts implements LoginAttempts {

        private final Map<String, Integer> failures = new HashMap<>();

        @Override
        public boolean isBlocked(String email) {
            return failures.getOrDefault(email, 0) >= 5;
        }

        @Override
        public void recordFailure(String email) {
            failures.merge(email, 1, Integer::sum);
        }

        @Override
        public void reset(String email) {
            failures.remove(email);
        }
    }
}