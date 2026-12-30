package com.liveauctions.api.auction.adapter.out.n8n;

import com.liveauctions.api.user.application.port.in.CurrentUserUseCase;
import com.liveauctions.api.user.domain.PendingPayment;
import com.liveauctions.api.user.domain.UnknownUserException;
import com.liveauctions.api.user.domain.UserAccount;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** The user module for these tests: only the accounts it was given. */
record FakeAccounts(Map<UUID, UserAccount> accounts) implements CurrentUserUseCase {

    @Override
    public UserAccount current(UUID userId) {
        return Optional.ofNullable(accounts.get(userId)).orElseThrow(() -> new UnknownUserException(userId));
    }

    /** The e-mails say nothing about what somebody owes. */
    @Override
    public List<PendingPayment> pendingPayments(UUID userId) {
        throw new UnsupportedOperationException();
    }
}
