package com.liveauctions.api.payment.domain;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * The bid to charge, read by the server from the closed auction (GPW-131): the WON bid of a CLOSED
 * auction whose outcome is still PENDING. Its amount is the final price; no client sends it.
 */
public record WinningBid(UUID auctionId, UUID bidId, UUID bidderId, BigDecimal amount) {
}
