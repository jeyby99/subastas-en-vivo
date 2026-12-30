package com.liveauctions.api.user.adapter.in.web;

import com.liveauctions.api.shared.valkey.SharedCounters;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Failed sign-ins per client IP (OWASP A07, GPW-120). The use case already blocks one email after
 * five failures; this stops one client from trying many emails. The limit is higher than per email
 * because a classroom or an office goes out through one public IP.
 *
 * <p>The IP is {@code request.getRemoteAddr()}. With {@code server.forward-headers-strategy=native},
 * Tomcat reads {@code X-Forwarded-For} only from private proxies such as Nginx, so a client cannot
 * fake it; behind the API Gateway, GatewayClientAddressFilter sets it. The instances share the count (GPW-199,
 * point 4). Each one also keeps its own in memory, for when Valkey does not answer.
 */
@Component
class SignInLimitPerClient {

    /** Above this many tracked clients, expired entries are dropped so the map cannot grow forever. */
    private static final int CLEANUP_THRESHOLD = 10_000;

    private record Failures(int count, Instant since) {
    }

    private final Map<String, Failures> failures = new ConcurrentHashMap<>();
    private final SharedCounters shared;
    private final Clock clock;
    private final int maximumFailures;
    private final Duration window;

    SignInLimitPerClient(SharedCounters shared, Clock clock,
            @Value("${app.security.sign-in.max-failures-per-client:20}") int maximumFailures,
            @Value("${app.security.sign-in.window:PT15M}") Duration window) {
        this.shared = shared;
        this.clock = clock;
        this.maximumFailures = maximumFailures;
        this.window = window;
    }

    boolean isBlocked(String client) {
        var count = shared.read(key(client));
        if (count.isPresent()) {
            return count.getAsLong() >= maximumFailures;
        }
        Failures current = failures.get(client);
        return current != null && current.count() >= maximumFailures && !expired(current);
    }

    void recordFailure(String client) {
        if (failures.size() > CLEANUP_THRESHOLD) {
            failures.values().removeIf(this::expired);
        }
        failures.compute(client, (key, current) -> current == null || expired(current)
                ? new Failures(1, clock.instant())
                : new Failures(current.count() + 1, current.since()));
        shared.increment(key(client), window);
    }

    private static String key(String client) {
        return "sign-in:client:" + client;
    }

    private boolean expired(Failures current) {
        return clock.instant().isAfter(current.since().plus(window));
    }
}
