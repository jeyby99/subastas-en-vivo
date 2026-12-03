package com.liveauctions.api.user.domain;

/** Wrong email or password. On purpose, it does not say which one. */
public class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException() {
        super("Wrong email or password.");
    }
}