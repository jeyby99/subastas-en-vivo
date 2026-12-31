package com.liveauctions.api.user.adapter;

import com.liveauctions.api.user.application.UserService;
import com.liveauctions.api.user.application.port.out.PasswordHasher;
import com.liveauctions.api.user.application.port.out.PendingPayments;
import com.liveauctions.api.user.application.port.out.TokenIssuer;
import com.liveauctions.api.user.application.port.out.UserAccounts;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import com.liveauctions.api.user.application.port.out.LoginAttempts;

/** Wires the framework-free user application layer into Spring. */
@Configuration
class UserConfiguration {

    @Bean
    UserService userService(UserAccounts accounts, PasswordHasher passwords, TokenIssuer tokens,
            LoginAttempts attempts, PendingPayments pendingPayments) {
        return new UserService(accounts, passwords, tokens, attempts, pendingPayments);
    }
}