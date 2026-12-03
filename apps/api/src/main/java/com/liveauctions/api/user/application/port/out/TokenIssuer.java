package com.liveauctions.api.user.application.port.out;

import com.liveauctions.api.user.domain.UserAccount;

/** Signs the token a user sends on every request (a JWT in production). */
public interface TokenIssuer {

    String issue(UserAccount account);
}