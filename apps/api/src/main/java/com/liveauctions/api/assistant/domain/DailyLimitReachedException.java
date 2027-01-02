package com.liveauctions.api.assistant.domain;

import java.time.Duration;

/** One person, or all of them together, already used the provider as much as the platform allows in one day (UTC). */
public class DailyLimitReachedException extends RuntimeException {

    private final Duration retryAfter;

    private DailyLimitReachedException(String message, Duration retryAfter) {
        super(message);
        this.retryAfter = retryAfter;
    }

    public static DailyLimitReachedException ofOneUser(Duration retryAfter) {
        return new DailyLimitReachedException(
                "You used all your searches, questions and suggestions of today. The count starts again at 00:00 UTC.",
                retryAfter);
    }

    public static DailyLimitReachedException ofEverybody(Duration retryAfter) {
        return new DailyLimitReachedException(
                "The assistant reached its limit of today. The count starts again at 00:00 UTC.", retryAfter);
    }

    public Duration retryAfter() {
        return retryAfter;
    }
}
