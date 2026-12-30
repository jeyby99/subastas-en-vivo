package com.liveauctions.api.shared.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** GPW-91, criterion 1: which rejected bid writes the line. No Spring and no real time. */
class RepeatedBidLimitTest {

    private static final Instant START = Instant.parse("2026-12-29T15:00:05Z");

    private Instant now = START;
    private final RepeatedBidLimit limit = new RepeatedBidLimit(() -> now);

    private boolean rejectedAt(String user, String afterTheStart) {
        now = START.plus(Duration.parse(afterTheStart));
        return limit.isRepeated(user);
    }

    @Test
    void theThirdDifferentMinuteIsRepeated() {
        assertThat(rejectedAt("sara", "PT0M")).isFalse();
        assertThat(rejectedAt("sara", "PT1M")).isFalse();
        assertThat(rejectedAt("sara", "PT2M")).isTrue();
    }

    @Test
    void manyRejectionsInTwoMinutesAreNot() {
        for (int second = 0; second < 50; second++) {
            assertThat(rejectedAt("sara", "PT" + second + "S")).isFalse();
        }
        for (int second = 0; second < 50; second++) {
            assertThat(rejectedAt("sara", "PT1M" + second + "S")).isFalse();
        }
    }

    @Test
    void aMinuteCountsOnlyForTenMinutes() {
        rejectedAt("sara", "PT0M");
        rejectedAt("sara", "PT5M");

        assertThat(rejectedAt("sara", "PT10M")).isFalse(); // the first one is ten minutes old
        assertThat(rejectedAt("sara", "PT14M")).isTrue();
    }

    @Test
    void theThirdMinuteCountsJustBeforeTheTenMinutes() {
        rejectedAt("sara", "PT0M");
        rejectedAt("sara", "PT5M");

        assertThat(rejectedAt("sara", "PT9M59S")).isTrue();
    }

    @Test
    void aUserWhoGoesOnGivesOneLineEveryTenMinutes() {
        List<Integer> minutes = new ArrayList<>();
        for (int minute = 1; minute <= 25; minute++) {
            if (rejectedAt("sara", "PT" + minute + "M")) {
                minutes.add(minute);
            }
        }

        assertThat(minutes).containsExactly(3, 13, 23);
    }

    @Test
    void eachUserHasTheirOwnCount() {
        rejectedAt("sara", "PT0M");
        rejectedAt("sara", "PT1M");
        assertThat(rejectedAt("luis", "PT2M")).isFalse();
        assertThat(rejectedAt("sara", "PT2M")).isTrue();
        assertThat(rejectedAt("luis", "PT3M")).isFalse();
        assertThat(rejectedAt("luis", "PT4M")).isTrue();
    }

    @Test
    void forgetsTheUsersOfMoreThanTenMinutesAgo() {
        rejectedAt("sara", "PT0M");
        rejectedAt("luis", "PT5M");
        assertThat(limit.size()).isEqualTo(2);

        rejectedAt("ana", "PT11M");

        assertThat(limit.size()).isEqualTo(2);
    }
}
