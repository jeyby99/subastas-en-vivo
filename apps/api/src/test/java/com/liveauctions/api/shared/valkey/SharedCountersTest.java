package com.liveauctions.api.shared.valkey;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** The counters against a real Valkey, also when it does not answer (GPW-226, criterion 6). */
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class SharedCountersTest {

    private static final Duration LIFE = Duration.ofMinutes(15);

    @Container
    private static final GenericContainer<?> VALKEY =
            new GenericContainer<>("valkey/valkey:8-alpine").withExposedPorts(6379);

    private Instant now = Instant.parse("2026-12-30T15:00:00Z");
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
    private final SharedCounters counters = new SharedCounters(address(), clock);

    private static String address() {
        return "redis://" + VALKEY.getHost() + ":" + VALKEY.getMappedPort(6379);
    }

    @AfterEach
    void close() {
        counters.destroy();
    }

    @Test
    void countsReadsAndDeletes() {
        assertThat(counters.read("a")).hasValue(0);
        assertThat(counters.increment("a", LIFE)).hasValue(1);
        assertThat(counters.increment("a", LIFE)).hasValue(2);
        assertThat(counters.read("a")).hasValue(2);
        assertThat(counters.read("b")).hasValue(0);

        counters.delete("a");

        assertThat(counters.read("a")).hasValue(0);
    }

    /** More failures must not make the block longer. */
    @Test
    void theCounterEndsAfterItsFirstIncrement() throws Exception {
        counters.increment("c", Duration.ofSeconds(100));
        counters.increment("c", Duration.ofSeconds(9000));

        String left = VALKEY.execInContainer("valkey-cli", "ttl", "live-auctions:count:c").getStdout().trim();
        assertThat(Integer.parseInt(left)).isBetween(1, 100);
    }

    @Test
    void withoutAnAnswerItIsEmptyAndRestsForFiveSeconds(CapturedOutput output) {
        VALKEY.getDockerClient().pauseContainerCmd(VALKEY.getContainerId()).exec();
        try {
            assertThat(counters.increment("ana@test.local", LIFE)).isEmpty();
            Instant start = Instant.now();
            for (int i = 0; i < 100; i++) {
                assertThat(counters.read("ana@test.local")).isEmpty();
            }
            assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofMillis(500));
        } finally {
            VALKEY.getDockerClient().unpauseContainerCmd(VALKEY.getContainerId()).exec();
        }
        assertThat(output.getAll()).containsOnlyOnce("Valkey does not answer").doesNotContain("ana@test.local");

        now = now.plus(SharedCounters.REST);

        assertThat(counters.read("d")).hasValue(0);
    }

    @Test
    void withoutAnAddressItIsAlwaysEmpty() {
        SharedCounters none = new SharedCounters("", clock);

        assertThat(none.increment("e", LIFE)).isEmpty();
        assertThat(none.read("e")).isEmpty();
        none.delete("e");
        none.destroy();
    }
}
