package com.liveauctions.api.assistant.application;

import com.liveauctions.api.assistant.domain.DailyLimitReachedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The most times in one day (UTC) that the provider can be used: by all the people together, and by each of them, so
 * one person cannot leave the others without it. One count for every operation with AI, as GPW-152 and GPW-153
 * agreed. It is in memory: each instance has its own, and it starts again with the API.
 */
public class DailyLimit {

    private final int perDay;
    private final int perUser;
    private final Clock clock;
    /** Only who used the provider today, so it never has more people than perDay. */
    private final Map<UUID, Integer> usedBy = new HashMap<>();
    private LocalDate day;
    private int used;

    /**
     * @param perDay everybody together
     * @param perUser the part of it that one person can use
     */
    public DailyLimit(int perDay, int perUser, Clock clock) {
        this.perDay = perDay;
        this.perUser = perUser;
        this.clock = clock;
    }

    /**
     * Call it before the provider. It throws DailyLimitReachedException when nothing is left for this person or for
     * everybody, and then it counts nothing.
     */
    public synchronized void use(UUID userId) {
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        if (!today.equals(day)) {
            day = today;
            used = 0;
            usedBy.clear();
        }
        Duration untilTomorrow = Duration.between(now, today.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant());
        if (usedBy.getOrDefault(userId, 0) >= perUser) {
            throw DailyLimitReachedException.ofOneUser(untilTomorrow);
        }
        if (used >= perDay) {
            throw DailyLimitReachedException.ofEverybody(untilTomorrow);
        }
        used++;
        usedBy.merge(userId, 1, Integer::sum);
    }
}
