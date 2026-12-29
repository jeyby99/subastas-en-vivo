package com.liveauctions.api.auction.application.port.out;

import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.NewAuction;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** What the application needs from storage. The persistence adapter decides how. */
public interface AuctionRepository {

    List<Auction> search(AuctionFilter filter);

    Optional<Auction> findById(UUID id);

    /**
     * Saves the item and its OPEN auction in one transaction and returns the saved auction. The key and
     * fingerprint of the request may be null (GPW-229).
     */
    Auction create(UUID sellerId, NewAuction newAuction, String idempotencyKey, String fingerprint);

    default Auction create(UUID sellerId, NewAuction newAuction) {
        return create(sellerId, newAuction, null, null);
    }

    /**
     * Inside a transaction: locks the row of the seller until it ends, so two requests with one key of one
     * seller run one after the other, then finds the auction published with that key (GPW-229).
     */
    Optional<KeyedAuction> lockSellerAndFindByKey(UUID sellerId, String idempotencyKey);

    /** An auction and the fingerprint of the request that published it. */
    record KeyedAuction(Auction auction, String fingerprint) {
    }

    /** Ids of OPEN auctions whose closing time is not after {@code now}, oldest first, at most {@code limit}. */
    List<UUID> findDueIds(Instant now, int limit);
}