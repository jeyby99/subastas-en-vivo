package com.liveauctions.api.user.application.port.in;

import com.liveauctions.api.user.domain.PendingPayment;
import com.liveauctions.api.user.domain.UserAccount;
import java.util.List;
import java.util.UUID;

public interface CurrentUserUseCase {

    UserAccount current(UUID userId);

    /** What the user must pay, the nearest deadline first (GPW-85). With any of them, they cannot bid. */
    List<PendingPayment> pendingPayments(UUID userId);
}