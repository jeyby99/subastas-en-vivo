package com.liveauctions.api.assistant.application;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.type;

import com.liveauctions.api.assistant.domain.DailyLimitReachedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class DailyLimitTest {

    private Instant now = Instant.parse("2026-12-30T22:30:00Z");
    private final Clock clock = new MovingClock();
    private final DailyLimit limit = new DailyLimit(2, clock);

    private class MovingClock extends Clock {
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
    }

    @Test
    void theThirdUseOfTheDayWaitsUntilMidnightAndTheNextDayStartsAgain() {
        limit.use();
        limit.use();

        assertThatThrownBy(limit::use).asInstanceOf(type(DailyLimitReachedException.class))
                .extracting(DailyLimitReachedException::retryAfter).isEqualTo(Duration.ofMinutes(90));

        now = Instant.parse("2026-12-31T00:00:00Z");
        assertThatCode(limit::use).doesNotThrowAnyException();
    }

    @Test
    void aLimitOfZeroTurnsTheProviderOff() {
        assertThatThrownBy(new DailyLimit(0, clock)::use).isInstanceOf(DailyLimitReachedException.class);
    }
}
