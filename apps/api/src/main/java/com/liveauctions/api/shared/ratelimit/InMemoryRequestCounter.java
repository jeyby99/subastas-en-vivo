package com.liveauctions.api.shared.ratelimit;

import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * The counters of the current minute. A new minute drops the old counters, so the map does not
 * grow with every new address. The count of one instance: SharedRequestCounter uses it when Valkey does
 * not answer.
 */
@Component
class InMemoryRequestCounter implements RequestCounter {

    private final Map<String, Integer> counts = new HashMap<>();
    private long minute = Long.MIN_VALUE;

    @Override
    public synchronized int increment(String key, long minute) {
        if (minute != this.minute) {
            counts.clear();
            this.minute = minute;
        }
        return counts.merge(key, 1, Integer::sum);
    }

    synchronized int size() {
        return counts.size();
    }
}
