package com.liveauctions.api.auction.application.port.out;

import com.liveauctions.api.auction.domain.BidRejection;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** The record of the bids that broke a rule (GPW-80). It is only for an audit: no screen shows it. */
public interface RejectedBids {

    /** Saves one, in the caller's transaction. */
    void save(UUID auctionId, UUID bidderId, BigDecimal amount, BidRejection reason, Instant now);
}
