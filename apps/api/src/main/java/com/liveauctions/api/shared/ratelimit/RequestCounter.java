package com.liveauctions.api.shared.ratelimit;

/**
 * Counts requests per key within one fixed minute (GPW-226). In memory for now; GPW-199 adds the
 * Valkey adapter, so that two instances share the count.
 */
public interface RequestCounter {

    /** Adds one request to the key in that minute (epoch minute) and returns the count so far. */
    int increment(String key, long minute);
}
