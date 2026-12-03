package com.liveauctions.api.user.domain;

import java.util.UUID;

/** A valid token names a user that no longer exists. */
public class UnknownUserException extends RuntimeException {

    public UnknownUserException(UUID id) {
        super("No user with id " + id);
    }
}