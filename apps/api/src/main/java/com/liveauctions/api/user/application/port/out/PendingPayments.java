package com.liveauctions.api.user.application.port.out;

import com.liveauctions.api.user.domain.PendingPayment;
import java.util.List;
import java.util.UUID;

/** The purchases that a user must pay (GPW-85). The payment module implements it. */
public interface PendingPayments {

    /** The nearest deadline first; empty when the user owes nothing. */
    List<PendingPayment> of(UUID userId);
}
