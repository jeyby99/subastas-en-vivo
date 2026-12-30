package com.liveauctions.api.shared.valkey;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.OptionalLong;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Counters in Valkey, the same for every instance of an environment (GPW-150). The answer is empty without
 * APP_VALKEY_URL or when Valkey does not answer: then the caller uses its own count in memory.
 */
@Component
public class SharedCounters implements DisposableBean {

    /** After a failure, how long nobody asks Valkey, so a stopped one does not make each request wait. */
    static final Duration REST = Duration.ofSeconds(5);

    private static final Logger log = LoggerFactory.getLogger(SharedCounters.class);
    private static final String PREFIX = "live-auctions:count:";
    /** Both steps or none: a counter without its end would block somebody for ever. */
    private static final RedisScript<Long> INCREMENT = RedisScript.of("""
            local count = redis.call('incr', KEYS[1])
            redis.call('expire', KEYS[1], ARGV[1], 'NX')
            return count
            """, Long.class);

    private final Clock clock;
    private final LettuceConnectionFactory connections;
    private final StringRedisTemplate valkey;
    private volatile Instant restsUntil = Instant.MIN;

    public SharedCounters(@Value("${app.valkey.url}") String url, Clock clock) {
        this.clock = clock;
        connections = url.isBlank() ? null : ValkeyConnections.open(url);
        valkey = connections == null ? null : new StringRedisTemplate(connections);
    }

    /** Adds one and returns the count. The counter ends {@code life} after its first increment. */
    public OptionalLong increment(String key, Duration life) {
        return ask(() -> valkey.execute(INCREMENT, List.of(PREFIX + key), String.valueOf(life.toSeconds())));
    }

    public OptionalLong read(String key) {
        return ask(() -> {
            String count = valkey.opsForValue().get(PREFIX + key);
            return count == null ? 0 : Long.parseLong(count);
        });
    }

    public void delete(String key) {
        ask(() -> Boolean.TRUE.equals(valkey.delete(PREFIX + key)) ? 1 : 0);
    }

    private OptionalLong ask(LongSupplier question) {
        if (valkey == null || clock.instant().isBefore(restsUntil)) {
            return OptionalLong.empty();
        }
        try {
            return OptionalLong.of(question.getAsLong());
        } catch (RuntimeException e) {
            restsUntil = clock.instant().plus(REST);
            // Without the key: it can have an address or an e-mail (GPW-127).
            log.warn("Valkey does not answer. This instance counts the limits on its own for {} seconds: {}",
                    REST.toSeconds(), NestedExceptionUtils.getMostSpecificCause(e).getClass().getSimpleName());
            return OptionalLong.empty();
        }
    }

    @Override
    public void destroy() {
        if (connections != null) {
            connections.destroy();
        }
    }
}
