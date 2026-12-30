package com.liveauctions.api.user.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.shared.valkey.SharedCounters;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/** The per-client limit with a small maximum and a clock the test moves by hand. */
class SignInLimitPerClientTest {

    private Instant now = Instant.parse("2026-12-09T15:00:00Z");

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

    private final SignInLimitPerClient limit = new SignInLimitPerClient(new SharedCounters("", clock), clock, 3,
            Duration.ofMinutes(15));

    @Test
    void blocksAClientAtTheMaximumAndNotBefore() {
        limit.recordFailure("203.0.113.7");
        limit.recordFailure("203.0.113.7");
        assertThat(limit.isBlocked("203.0.113.7")).isFalse();

        limit.recordFailure("203.0.113.7");

        assertThat(limit.isBlocked("203.0.113.7")).isTrue();
    }

    @Test
    void countsEachClientOnItsOwn() {
        for (int i = 0; i < 3; i++) {
            limit.recordFailure("203.0.113.7");
        }

        assertThat(limit.isBlocked("198.51.100.9")).isFalse();
    }

    @Test
    void unblocksTheClientWhenTheWindowEnds() {
        for (int i = 0; i < 3; i++) {
            limit.recordFailure("203.0.113.7");
        }

        now = now.plus(Duration.ofMinutes(15)).plusSeconds(1);

        assertThat(limit.isBlocked("203.0.113.7")).isFalse();
    }
}
