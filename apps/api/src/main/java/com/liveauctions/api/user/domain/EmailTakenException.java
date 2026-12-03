package com.liveauctions.api.user.domain;

/** Someone already registered this email. */
public class EmailTakenException extends RuntimeException {

    public EmailTakenException() {
        super("An account with that email already exists.");
    }
}