package com.liveauctions.api.user.domain;

/** A field of a registration or sign-in is invalid; {@link #field()} names it. */
public class InvalidUserException extends RuntimeException {

    private final String field;

    public InvalidUserException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}