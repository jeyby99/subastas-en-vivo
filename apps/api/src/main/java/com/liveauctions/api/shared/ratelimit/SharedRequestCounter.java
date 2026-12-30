package com.liveauctions.api.shared.ratelimit;

import com.liveauctions.api.shared.valkey.SharedCounters;
import java.time.Duration;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * One count for all the instances (GPW-226, criteria 5 and 6). It also counts in memory, so the limit goes
 * on from there when Valkey does not answer.
 */
@Primary
@Component
class SharedRequestCounter implements RequestCounter {

    /** The minute, and one more for the instances whose clock is late. */
    private static final Duration LIFE = Duration.ofMinutes(2);

    private final SharedCounters shared;
    private final InMemoryRequestCounter own;

    SharedRequestCounter(SharedCounters shared, InMemoryRequestCounter own) {
        this.shared = shared;
        this.own = own;
    }

    @Override
    public int increment(String key, long minute) {
        int ownCount = own.increment(key, minute);
        return (int) shared.increment("requests:" + minute + ":" + key, LIFE).orElse(ownCount);
    }
}
