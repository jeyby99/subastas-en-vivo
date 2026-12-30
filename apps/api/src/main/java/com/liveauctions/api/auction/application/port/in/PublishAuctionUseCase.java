package com.liveauctions.api.auction.application.port.in;

import com.liveauctions.api.auction.domain.NewAuction;
import java.util.UUID;

/** A seller publishes an item; the auction opens at once. */
public interface PublishAuctionUseCase {

    /**
     * A repeat by the same seller with the same Idempotency-Key and data returns the first auction; with
     * other data it throws IdempotencyKeyReusedException. Without a key every request publishes.
     */
    Publication publish(UUID sellerId, NewAuction newAuction, String idempotencyKey);
}
