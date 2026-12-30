package com.liveauctions.api.payment.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** The status of one payment attempt and the moment when it got it, for the audit trail (GPW-149). */
public record PaymentStep(UUID bidId, int attemptNumber, PaymentStatus status, BigDecimal amount, Instant at) {
}
