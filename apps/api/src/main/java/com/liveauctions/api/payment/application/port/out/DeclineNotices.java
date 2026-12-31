package com.liveauctions.api.payment.application.port.out;

import com.liveauctions.api.payment.domain.PaymentAttempt;
import java.time.Instant;

/**
 * Tells the winner that their charge was declined and until when another card can pay it (GPW-85). Called after
 * the commit, and only when no other card of the winner is being charged. It must return without waiting.
 */
public interface DeclineNotices {

    /** Nobody to tell, e.g. an environment without n8n. */
    DeclineNotices NONE = (attempt, deadline) -> { };

    void chargeDeclined(PaymentAttempt attempt, Instant deadline);
}
