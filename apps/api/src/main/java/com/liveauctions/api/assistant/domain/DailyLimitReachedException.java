package com.liveauctions.api.assistant.domain;

import java.time.Duration;

/** The team already used the provider as much as it allows itself in one day. */
public class DailyLimitReachedException extends RuntimeException {

    private final Duration retryAfter;

    public DailyLimitReachedException(Duration retryAfter) {
        super("The assistant reached its limit of today. Try again tomorrow.");
        this.retryAfter = retryAfter;
    }

    public Duration retryAfter() {
        return retryAfter;
    }
}
