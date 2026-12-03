package com.liveauctions.api.user.application.port.in;

import com.liveauctions.api.user.domain.UserAccount;

/** A signed-in user and the JWT that proves it. */
public record Session(String token, UserAccount user) {
}