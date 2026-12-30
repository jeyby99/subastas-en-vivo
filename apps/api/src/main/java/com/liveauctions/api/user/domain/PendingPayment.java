package com.liveauctions.api.user.domain;

import com.liveauctions.api.payment.domain.PaymentStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * A purchase of the user whose charge was declined and that is not paid yet (GPW-85). Only its winner sees it.
 *
 * @param paymentStatus FAILED: another card pays it. PENDING: its new charge is in progress
 */
public record PendingPayment(UUID auctionId, String title, BigDecimal amount, Instant deadline,
                             PaymentStatus paymentStatus) {
}
