package com.liveauctions.api.shared.monitoring;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.shared.monitoring.ApiHealth.Report;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** GPW-91, criteria 2 and 5: when each line is due. No Spring and no real time. */
class ApiHealthTest {

    private static final Duration MINUTE = Duration.ofMinutes(1);

    private Instant now = Instant.parse("2026-12-27T15:00:00Z");
    private final ApiHealth health = new ApiHealth(() -> now);
    /** Like the real meter, it only grows. */
    private RequestTotals sinceTheStart = RequestTotals.NONE;

    private Report nextMinute(int requests, int serverErrors) {
        return after(MINUTE, requests, serverErrors);
    }

    private Report after(Duration time, int requests, int serverErrors) {
        now = now.plus(time);
        sinceTheStart = new RequestTotals(sinceTheStart.requests() + requests,
                sinceTheStart.serverErrors() + serverErrors, sinceTheStart.time().plusMillis(10L * requests));
        return health.check(sinceTheStart);
    }

    /** Also the first reading after the start: the meter starts from zero with the API. */
    @ParameterizedTest(name = "{0} requests with {1} server errors: {2}")
    @CsvSource({
            "19, 19, false", // too few requests to say anything
            "20, 2, true",
            "20, 1, false", // exactly 5%
            "100, 5, false", // exactly 5%
            "100, 6, true",
            "0, 0, false"})
    void theErrorRateIsHighFromTwentyRequestsAndAboveFivePercent(int requests, int serverErrors, boolean high) {
        assertThat(nextMinute(requests, serverErrors).errorRateHigh()).isEqualTo(high);
    }

    @Test
    void forgetsWhatIsOlderThanFiveMinutes() {
        nextMinute(1000, 40); // 4%, no line
        for (int minute = 2; minute <= 5; minute++) {
            assertThat(nextMinute(5, 1).errorRateHigh()).isFalse();
        }

        Report sixth = nextMinute(5, 1);

        assertThat(sixth.lastFiveMinutes()).isEqualTo(new RequestTotals(25, 5, Duration.ofMillis(250)));
        assertThat(sixth.lastFiveMinutes().averageMillis()).isEqualTo(10);
        assertThat(sixth.errorRateHigh()).isTrue();
    }

    @Test
    void writesOneLineEveryFiveMinutesWhileTheProblemGoesOn() {
        List<Integer> minutes = new ArrayList<>();
        for (int minute = 1; minute <= 12; minute++) {
            if (nextMinute(50, 50).errorRateHigh()) {
                minutes.add(minute);
            }
        }

        assertThat(minutes).containsExactly(1, 6, 11);
    }

    @Test
    void aRateThatGoesUpAndDownDoesNotWriteMoreLines() {
        assertThat(nextMinute(100, 6).errorRateHigh()).isTrue();
        assertThat(nextMinute(100, 0).errorRateHigh()).isFalse(); // 3%
        assertThat(nextMinute(100, 50).errorRateHigh()).isFalse(); // high again, but too soon

        nextMinute(100, 0);
        nextMinute(100, 0);
        assertThat(nextMinute(100, 0).errorRateHigh()).isTrue();
    }

    @Test
    void theStatisticsAreDueEveryFiveMinutesAlsoWithoutRequests() {
        List<Integer> minutes = new ArrayList<>();
        for (int minute = 1; minute <= 11; minute++) {
            Report report = nextMinute(0, 0);
            if (report.statsDue()) {
                minutes.add(minute);
                assertThat(report.lastFiveMinutes().averageMillis()).isZero();
            }
        }

        assertThat(minutes).containsExactly(5, 10);
    }

    /** The task never runs at the exact millisecond: a little early must not wait for one more minute. */
    @Test
    void aTaskThatRunsALittleEarlyDoesNotLoseAMinute() {
        assertThat(nextMinute(100, 100).errorRateHigh()).isTrue();
        nextMinute(0, 0);
        nextMinute(0, 0);
        nextMinute(0, 0);
        assertThat(after(MINUTE.minusMillis(20), 0, 0).statsDue()).isTrue();

        Report sixth = after(MINUTE, 30, 30);

        assertThat(sixth.errorRateHigh()).isTrue();
        assertThat(sixth.lastFiveMinutes().requests()).isEqualTo(30);
    }
}
