package com.liveauctions.api.user.application.port.out;

/** Counts failed sign-ins per email, to stop password guessing. */
public interface LoginAttempts {

    boolean isBlocked(String email);

    void recordFailure(String email);

    void reset(String email);
}