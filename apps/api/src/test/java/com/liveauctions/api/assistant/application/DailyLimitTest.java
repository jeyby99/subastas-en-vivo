package com.liveauctions.api.assistant.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.type;

import com.liveauctions.api.assistant.domain.DailyLimitReachedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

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

        assertThatThrownBy(() -> limit.use(ANA)).hasMessageStartingWith("You used all your searches, questions and suggestions")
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

    /** Ten people insist at the same moment. First each one reaches their own limit, then the one of everybody. */
    @ParameterizedTest
    @CsvSource({"100000, 5000, 50000", "30000, 5000, 30000"})
    void manyRequestsAtTheSameTimeNeverGoOverALimit(int perDay, int perUser, int total) throws Exception {
        DailyLimit limit = new DailyLimit(perDay, perUser, clock);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService threads = Executors.newFixedThreadPool(20);
        try {
            List<Future<Integer>> accepted = new ArrayList<>();
            for (int person = 0; person < 10; person++) {
                UUID id = UUID.randomUUID();
                accepted.add(threads.submit(() -> acceptedOf(limit, id, start)));
                accepted.add(threads.submit(() -> acceptedOf(limit, id, start)));
            }
            start.countDown();

            int sum = 0;
            for (int i = 0; i < accepted.size(); i += 2) {
                int ofOnePerson = accepted.get(i).get() + accepted.get(i + 1).get();
                assertThat(ofOnePerson).isLessThanOrEqualTo(perUser);
                sum += ofOnePerson;
            }
            assertThat(sum).isEqualTo(total);
        } finally {
            threads.shutdownNow();
        }
    }

    private static int acceptedOf(DailyLimit limit, UUID person, CountDownLatch start) throws InterruptedException {
        start.await();
        int accepted = 0;
        for (int i = 0; i < 10_000; i++) {
            try {
                limit.use(person);
                accepted++;
            } catch (DailyLimitReachedException refused) {
                // Over a limit, so it does not count.
            }
        }
        return accepted;
    }

    private static void use(DailyLimit limit, UUID person, int times) {
        for (int i = 0; i < times; i++) {
            limit.use(person);
        }
    }
}
