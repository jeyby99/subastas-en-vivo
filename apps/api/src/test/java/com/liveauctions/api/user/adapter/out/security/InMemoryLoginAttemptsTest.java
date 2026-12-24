package com.liveauctions.api.user.adapter.out.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** The 15-minute window, with a clock the test moves by hand. */
class InMemoryLoginAttemptsTest {

    private Instant now = Instant.parse("2026-12-03T15:00:00Z");

    private final Clock clock = new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    };

    private final InMemoryLoginAttempts attempts = new InMemoryLoginAttempts(clock);

    private void failFiveTimes(String email) {
        for (int i = 0; i < 5; i++) {
            attempts.recordFailure(email);
        }
    }

    @Test
    void blocksAnEmailAfterFiveFailures() {
        for (int i = 0; i < 4; i++) {
            attempts.recordFailure("ana@mail.com");
        }
        assertThat(attempts.isBlocked("ana@mail.com")).isFalse();

        attempts.recordFailure("ana@mail.com");

        assertThat(attempts.isBlocked("ana@mail.com")).isTrue();
        assertThat(attempts.isBlocked("other@mail.com")).isFalse();
    }

    @Test
    void unblocksTheEmailWhenTheWindowEnds() {
        failFiveTimes("ana@mail.com");

        now = now.plus(Duration.ofMinutes(16));

        assertThat(attempts.isBlocked("ana@mail.com")).isFalse();
    }

    /** Emails that never sign in are not reset, so without a cleanup they would stay until a restart. */
    @Test
    void dropsExpiredEmailsOnceItTracksTooMany() {
        for (int i = 0; i <= InMemoryLoginAttempts.CLEANUP_THRESHOLD; i++) {
            attempts.recordFailure("nobody-" + i + "@mail.com");
        }
        now = now.plus(Duration.ofMinutes(10));
        failFiveTimes("ana@mail.com");
        now = now.plus(Duration.ofMinutes(6));

        attempts.recordFailure("luis@mail.com");

        Map<?, ?> tracked = (Map<?, ?>) ReflectionTestUtils.getField(attempts, "failures");
        assertThat(tracked.keySet()).extracting(Object::toString)
                .containsExactlyInAnyOrder("ana@mail.com", "luis@mail.com");
        assertThat(attempts.isBlocked("ana@mail.com")).isTrue();
    }

    @Test
    void forgetsTheFailuresAfterASuccessfulSignIn() {
        failFiveTimes("ana@mail.com");

        attempts.reset("ana@mail.com");

        assertThat(attempts.isBlocked("ana@mail.com")).isFalse();
    }
}