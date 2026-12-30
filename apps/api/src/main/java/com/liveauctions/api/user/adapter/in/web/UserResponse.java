package com.liveauctions.api.user.adapter.in.web;

import com.liveauctions.api.user.domain.PendingPayment;
import com.liveauctions.api.user.domain.Role;
import com.liveauctions.api.user.domain.UserAccount;
import java.util.List;

/** The contract's User schema. */
record UserResponse(String id, String email, String displayName, String city, List<String> roles,
        boolean cardVerified, List<PendingPayment> pendingPayments) {

    static UserResponse from(UserAccount account, List<PendingPayment> pendingPayments) {
        return new UserResponse(account.id().toString(), account.email(), account.displayName(),
                account.city(), account.roles().stream().map(Role::name).sorted().toList(),
                account.cardVerified(), pendingPayments);
    }
}