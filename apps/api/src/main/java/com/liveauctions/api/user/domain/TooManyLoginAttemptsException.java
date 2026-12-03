package com.liveauctions.api.user.domain;

/** Too many failed sign-ins for one email; it is blocked for a while. */
public class TooManyLoginAttemptsException extends RuntimeException {

    public TooManyLoginAttemptsException() {
        super("Too many failed sign-ins. Try again in 15 minutes.");
    }
}