package com.liveauctions.api.user.adapter.out.security;

import com.liveauctions.api.shared.valkey.SharedCounters;
import com.liveauctions.api.user.application.port.out.LoginAttempts;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * The failed sign-ins of an e-mail, counted once for all the instances (GPW-199, point 4). It also counts in
 * memory, for when Valkey does not answer.
 */
@Primary
@Component
class SharedLoginAttempts implements LoginAttempts {

    private final SharedCounters shared;
    private final InMemoryLoginAttempts own;

    SharedLoginAttempts(SharedCounters shared, InMemoryLoginAttempts own) {
        this.shared = shared;
        this.own = own;
    }

    @Override
    public boolean isBlocked(String email) {
        var count = shared.read(key(email));
        return count.isPresent() ? count.getAsLong() >= InMemoryLoginAttempts.MAXIMUM_FAILURES : own.isBlocked(email);
    }

    @Override
    public void recordFailure(String email) {
        own.recordFailure(email);
        shared.increment(key(email), InMemoryLoginAttempts.WINDOW);
    }

    @Override
    public void reset(String email) {
        own.reset(email);
        shared.delete(key(email));
    }

    private static String key(String email) {
        return "sign-in:email:" + email;
    }
}
