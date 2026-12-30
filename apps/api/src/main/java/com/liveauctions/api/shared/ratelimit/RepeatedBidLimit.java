package com.liveauctions.api.shared.ratelimit;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.HashMap;
import java.util.Map;

/**
 * Decides when a user has passed the bid limit too often (GPW-91, criterion 1): in 3 different minutes of
 * the last 10. Many quick clicks in one minute count once. It says yes once per user in 10 minutes. Each
 * instance counts on its own, and a user is forgotten 10 minutes after the last rejection.
 */
class RepeatedBidLimit {

    private static final int MINUTES = 3;
    private static final Duration PERIOD = Duration.ofMinutes(10);

    private final InstantSource clock;
    private final Map<String, Rejections> users = new HashMap<>();

    RepeatedBidLimit(InstantSource clock) {
        this.clock = clock;
    }

    /** Call it for each rejected bid of a signed-in user. */
    synchronized boolean isRepeated(String user) {
        Instant now = clock.instant();
        Instant limit = now.minus(PERIOD);
        users.values().removeIf(rejections -> rejections.areOlderThan(limit));
        return users.computeIfAbsent(user, ignored -> new Rejections()).add(now, limit);
    }

    synchronized int size() {
        return users.size();
    }

    private static final class Rejections {

        /** The last rejection of each minute. */
        private final Map<Long, Instant> minutes = new HashMap<>();
        private Instant lastLine = Instant.MIN;

        boolean areOlderThan(Instant limit) {
            minutes.values().removeIf(rejection -> !rejection.isAfter(limit));
            return minutes.isEmpty();
        }

        boolean add(Instant now, Instant limit) {
            minutes.put(now.getEpochSecond() / 60, now);
            if (minutes.size() < MINUTES || lastLine.isAfter(limit)) {
                return false;
            }
            lastLine = now;
            return true;
        }
    }
}
