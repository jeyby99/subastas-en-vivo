package com.liveauctions.api.user.adapter.out.security;

import com.liveauctions.api.user.application.port.out.LoginAttempts;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Five failed sign-ins for one email within 15 minutes block it until the window ends.
 * Kept in memory, so each API replica counts on its own; a shared store (Redis) can replace it later.
 */
@Component
class InMemoryLoginAttempts implements LoginAttempts {

    static final int MAXIMUM_FAILURES = 5;
    static final Duration WINDOW = Duration.ofMinutes(15);
    /** Above this many tracked emails, expired entries are dropped so the map cannot grow forever. */
    static final int CLEANUP_THRESHOLD = 10_000;

    private record Failures(int count, Instant since) {
    }

    private final Map<String, Failures> failures = new ConcurrentHashMap<>();
    private final Clock clock;

    InMemoryLoginAttempts(Clock clock) {
        this.clock = clock;
    }

    @Override
    public boolean isBlocked(String email) {
        Failures current = failures.get(email);
        return current != null && current.count() >= MAXIMUM_FAILURES && !expired(current);
    }

    @Override
    public void recordFailure(String email) {
        if (failures.size() > CLEANUP_THRESHOLD) {
            failures.values().removeIf(this::expired);
        }
        failures.compute(email, (key, current) -> current == null || expired(current)
                ? new Failures(1, clock.instant())
                : new Failures(current.count() + 1, current.since()));
    }

    @Override
    public void reset(String email) {
        failures.remove(email);
    }

    private boolean expired(Failures current) {
        return clock.instant().isAfter(current.since().plus(WINDOW));
    }
}