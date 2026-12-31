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
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DailyLimitTest {

    private static final UUID ANA = UUID.randomUUID();
    private static final UUID LUIS = UUID.randomUUID();

    private Instant now = Instant.parse("2026-12-30T22:30:00Z");
    private final Clock clock = new MovingClock();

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
    void onePersonOverTheirLimitWaitsUntilMidnightAndTheOthersGoOn() {
        DailyLimit limit = new DailyLimit(10, 2, clock);
        use(limit, ANA, 2);

        assertThatThrownBy(() -> limit.use(ANA)).hasMessageStartingWith("You used all your searches and questions")
                .asInstanceOf(type(DailyLimitReachedException.class))
                .extracting(DailyLimitReachedException::retryAfter).isEqualTo(Duration.ofMinutes(90));
        assertThatCode(() -> use(limit, LUIS, 2)).doesNotThrowAnyException();
    }

    @Test
    void everybodyTogetherHasALimitToo() {
        DailyLimit limit = new DailyLimit(3, 2, clock);
        use(limit, ANA, 2);
        use(limit, LUIS, 1);

        assertThatThrownBy(() -> limit.use(LUIS)).hasMessageStartingWith("The assistant reached its limit")
                .asInstanceOf(type(DailyLimitReachedException.class))
                .extracting(DailyLimitReachedException::retryAfter).isEqualTo(Duration.ofMinutes(90));
    }

    @Test
    void theNextDayBothCountsStartAgain() {
        DailyLimit limit = new DailyLimit(2, 2, clock);
        use(limit, ANA, 2);

        now = Instant.parse("2026-12-30T23:59:59.999Z");
        assertThatThrownBy(() -> limit.use(ANA)).isInstanceOf(DailyLimitReachedException.class);

        now = Instant.parse("2026-12-31T00:00:00Z");
        assertThatCode(() -> use(limit, ANA, 2)).doesNotThrowAnyException();
        assertThatThrownBy(() -> limit.use(ANA)).isInstanceOf(DailyLimitReachedException.class);
    }

    /** If it counted, one person could use the limit of everybody only by insisting. */
    @Test
    void aRefusedUseDoesNotCount() {
        DailyLimit limit = new DailyLimit(3, 2, clock);
        use(limit, ANA, 2);
        for (int i = 0; i < 50; i++) {
            assertThatThrownBy(() -> limit.use(ANA)).isInstanceOf(DailyLimitReachedException.class);
        }

        assertThatCode(() -> limit.use(LUIS)).doesNotThrowAnyException();
    }

    @Test
    void aLimitOfZeroTurnsTheProviderOff() {
        assertThatThrownBy(() -> new DailyLimit(0, 20, clock).use(ANA)).isInstanceOf(DailyLimitReachedException.class);
        assertThatThrownBy(() -> new DailyLimit(100, 0, clock).use(ANA)).isInstanceOf(DailyLimitReachedException.class);
    }

    private static void use(DailyLimit limit, UUID person, int times) {
        for (int i = 0; i < times; i++) {
            limit.use(person);
        }
    }
}
