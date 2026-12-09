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

    /** Saves the item and its OPEN auction in one transaction and returns the saved auction. */
    Auction create(UUID sellerId, NewAuction newAuction);

    /** Ids of OPEN auctions whose closing time is not after {@code now}, oldest first, at most {@code limit}. */
    List<UUID> findDueIds(Instant now, int limit);
}