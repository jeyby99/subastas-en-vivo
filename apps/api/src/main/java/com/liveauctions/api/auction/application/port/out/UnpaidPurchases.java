package com.liveauctions.api.auction.application.port.out;

import java.util.Optional;
import java.util.UUID;

/** Tells who cannot bid because of a declined charge (BR-013, GPW-86). The payment module implements it. */
public interface UnpaidPurchases {

    /** The auction that this user must pay first, or empty when they can bid. Needs the caller's transaction. */
    Optional<UUID> firstUnpaidAuction(UUID userId);
}
