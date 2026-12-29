package com.liveauctions.api.shared.monitoring;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Decides, once a minute, if the error rate is high and if the statistics are due (GPW-91, criteria 2
 * and 5). It gets totals that only grow, so the last five minutes are the difference between two
 * readings. The first one is the start of the API, when every total was zero.
 */
class ApiHealth {

    private static final int MINIMUM_REQUESTS = 20;
    private static final int MAXIMUM_ERROR_PERCENT = 5;
    /** Five minutes, less half a run: the task may run some milliseconds early. */
    private static final Duration FIVE_MINUTES = Duration.ofMinutes(5).minusSeconds(30);

    private final InstantSource clock;
    private final Deque<Reading> readings = new ArrayDeque<>();
    private Instant lastStats;
    private Instant lastAlert = Instant.MIN;

    ApiHealth(InstantSource clock) {
        this.clock = clock;
        this.lastStats = clock.instant();
        readings.add(new Reading(lastStats, RequestTotals.NONE));
    }

    Report check(RequestTotals sinceTheStart) {
        Instant now = clock.instant();
        readings.addLast(new Reading(now, sinceTheStart));
        RequestTotals lastFiveMinutes = sinceTheStart.minus(fiveMinutesBefore(now));

        boolean alert = isHigh(lastFiveMinutes) && fiveMinutesPassed(lastAlert, now);
        if (alert) {
            lastAlert = now;
        }
        boolean stats = fiveMinutesPassed(lastStats, now);
        if (stats) {
            lastStats = now;
        }
        return new Report(lastFiveMinutes, alert, stats);
    }

    /** Drops the readings that are too old and gives the first one that is left. */
    private RequestTotals fiveMinutesBefore(Instant now) {
        Reading oldest = readings.removeFirst();
        while (!readings.isEmpty() && fiveMinutesPassed(readings.getFirst().at(), now)) {
            oldest = readings.removeFirst();
        }
        readings.addFirst(oldest);
        return oldest.totals();
    }

    private static boolean isHigh(RequestTotals totals) {
        return totals.requests() >= MINIMUM_REQUESTS
                && totals.serverErrors() * 100 > totals.requests() * MAXIMUM_ERROR_PERCENT;
    }

    private static boolean fiveMinutesPassed(Instant since, Instant now) {
        return !since.plus(FIVE_MINUTES).isAfter(now);
    }

    /** What to write after one reading. */
    record Report(RequestTotals lastFiveMinutes, boolean errorRateHigh, boolean statsDue) {
    }

    private record Reading(Instant at, RequestTotals totals) {
    }
}
