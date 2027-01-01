package com.liveauctions.api.auction.application.port.out;

import com.liveauctions.api.auction.domain.Auction;

/**
 * Tells another service that an auction closed (GPW-154, GPW-157). Called once for each close, after its
 * commit and outside the row lock. It must return without waiting for that service: the same run still
 * has other auctions to close.
 *
 * <p>It is not {@link AuctionEvents}: a change of the payment calls that port again, to update the
 * screens, and a notice there would go out twice.
 */
public interface ClosingNotices {

    /** Nobody to tell, e.g. an environment without that service. */
    ClosingNotices NONE = closed -> { };

    void auctionClosed(Auction closed);
}
