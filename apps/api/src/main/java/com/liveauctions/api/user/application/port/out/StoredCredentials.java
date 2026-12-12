package com.liveauctions.api.user.application.port.out;

import com.liveauctions.api.user.domain.UserAccount;

/** A user together with the saved password hash; only sign-in needs it. */
public record StoredCredentials(UserAccount account, String passwordHash) {

    @Override
    public String toString() {
        return "StoredCredentials[account=" + account + "]";
    }
}