package com.liveauctions.api.assistant.application;

import com.liveauctions.api.assistant.domain.DailyLimitReachedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * The most times in one day (UTC) that the people of the platform can use the provider, all together. One count
 * for every operation with AI, as GPW-152 and GPW-153 agreed. It is in memory: each instance has its own, and it
 * starts again with the API.
 */
public class DailyLimit {

    private final int perDay;
    private final Clock clock;
    private LocalDate day;
    private int used;

    public DailyLimit(int perDay, Clock clock) {
        this.perDay = perDay;
        this.clock = clock;
    }

    /** Call it before the provider. It throws DailyLimitReachedException when nothing is left. */
    public synchronized void use() {
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        if (!today.equals(day)) {
            day = today;
            used = 0;
        }
        if (used >= perDay) {
            throw new DailyLimitReachedException(
                    Duration.between(now, today.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()));
        }
        used++;
    }
}
