package com.liveauctions.api.auction.adapter.out.cache;

import com.liveauctions.api.shared.valkey.ValkeyConnections;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The answers of the auction queries in Valkey (GPW-148): one hash per auction (the auction and its bids)
 * and one for all the lists, so a change deletes everything that it makes old with one command.
 *
 * <p>In place of the deleted answers, a change leaves its moment in {@link #CHANGED}. It has two uses. The
 * replica may still be behind for a few seconds, so the queries read the primary meanwhile. And an answer is
 * saved only if that moment is the same as when its query began, so a slow query never brings an old price back.
 */
class AuctionCache implements AutoCloseable {

    /** How long an answer is kept, and how long the cache rests after a failure (see {@link #rest}). */
    static final Duration LIFE = Duration.ofSeconds(30);
    /** How long the replica is not trusted after a change. */
    static final Duration FRESH = Duration.ofSeconds(5);
    static final String LISTS = "live-auctions:lists";
    static final String CHANGED = "changed";

    private static final Logger log = LoggerFactory.getLogger(AuctionCache.class);
    private static final RedisScript<Long> SAVE = RedisScript.of("""
            if (redis.call('hget', KEYS[1], ARGV[1]) or '') ~= ARGV[2] then return 0 end
            redis.call('hset', KEYS[1], ARGV[3], ARGV[4])
            redis.call('expire', KEYS[1], ARGV[5], 'NX')
            return 1
            """, Long.class);
    private static final RedisScript<Long> CHANGE = RedisScript.of("""
            for _, key in ipairs(KEYS) do
              redis.call('del', key)
              redis.call('hset', key, ARGV[1], ARGV[2])
              redis.call('expire', key, ARGV[3])
            end
            return #KEYS
            """, Long.class);

    private final JsonMapper json = JsonMapper.builder().build();
    private final Clock clock;
    private final LettuceConnectionFactory connections;
    private final StringRedisTemplate valkey;
    private volatile Instant restsUntil = Instant.MIN;

    AuctionCache(String url, Clock clock) {
        this.clock = clock;
        connections = ValkeyConnections.open(url);
        valkey = new StringRedisTemplate(connections);
    }

    static String auction(UUID id) {
        return "live-auctions:auction:" + id;
    }

    /**
     * @param value       the answer, or null if it is not in the cache
     * @param changed     the last change ("" if there is none), or null if Valkey does not answer
     * @param readPrimary true when the replica may not have the last change yet
     */
    record Found<T>(T value, String changed, boolean readPrimary) {
    }

    <T> Found<T> find(String key, String answer, TypeReference<T> type) {
        if (clock.instant().isBefore(restsUntil)) {
            return new Found<>(null, null, true);
        }
        try {
            List<String> values = valkey.<String, String>opsForHash().multiGet(key, List.of(CHANGED, answer));
            String changed = values.get(0) == null ? "" : values.get(0);
            return new Found<>(read(values.get(1), type), changed, isFresh(changed));
        } catch (RuntimeException e) {
            rest(e);
            return new Found<>(null, null, true);
        }
    }

    /** The same as {@link Found#readPrimary}, for a query whose answer is not saved. */
    boolean readPrimary(String key) {
        if (clock.instant().isBefore(restsUntil)) {
            return true;
        }
        try {
            String changed = valkey.<String, String>opsForHash().get(key, CHANGED);
            return isFresh(changed == null ? "" : changed);
        } catch (RuntimeException e) {
            rest(e);
            return true;
        }
    }

    private boolean isFresh(String changed) {
        return !changed.isEmpty() && clock.instant().isBefore(Instant.parse(changed).plus(FRESH));
    }

    /** Does nothing if something changed after {@link #find} answered {@code changed}. */
    void save(String key, String answer, Object value, String changed) {
        if (changed == null) {
            return;
        }
        try {
            valkey.execute(SAVE, List.of(key), CHANGED, changed, answer, json.writeValueAsString(value),
                    String.valueOf(LIFE.toSeconds()));
        } catch (RuntimeException e) {
            rest(e);
        }
    }

    /** Must be called after the commit and before anyone is told about the change. */
    void changed(UUID auctionId) {
        try {
            valkey.execute(CHANGE, List.of(auction(auctionId), LISTS), CHANGED, clock.instant().toString(),
                    String.valueOf(LIFE.toSeconds()));
        } catch (RuntimeException e) {
            rest(e);
        }
    }

    /** An answer saved by another version of the API may have other fields: it counts as not found. */
    private <T> T read(String text, TypeReference<T> type) {
        if (text == null) {
            return null;
        }
        try {
            return json.readValue(text, type);
        } catch (JacksonException e) {
            log.warn("An answer of the cache cannot be read: {}", e.getOriginalMessage());
            return null;
        }
    }

    /**
     * After a failure the queries read the primary for as long as an answer lives. So an answer that could
     * not be deleted has expired when this instance looks at the cache again.
     */
    private void rest(RuntimeException e) {
        Instant now = clock.instant();
        if (!now.isBefore(restsUntil)) {
            log.warn("Valkey does not answer. The queries of the auctions read the primary for {} seconds: {}",
                    LIFE.toSeconds(), NestedExceptionUtils.getMostSpecificCause(e).toString());
        }
        restsUntil = now.plus(LIFE);
    }

    @Override
    public void close() {
        connections.destroy();
    }
}
