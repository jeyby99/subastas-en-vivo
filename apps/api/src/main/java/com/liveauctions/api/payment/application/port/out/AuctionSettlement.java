package com.liveauctions.api.payment.application.port.out;

import java.util.UUID;

/** What a payment changes on its auction (Flow 02). Needs the caller's transaction. */
public interface AuctionSettlement {

    /** The same row lock as bids and closing (ADR-0002), held until the transaction ends. */
    void lockAuction(UUID auctionId);

    /** A new version for the clients and, when the payment succeeded, the outcome SOLD (invariant 6). */
    void recordPayment(UUID auctionId, boolean succeeded);

    /** Nobody paid: a new version and the outcome CLOSED_WITHOUT_SALE. The bid and the winner stay (GPW-89). */
    void closeWithoutSale(UUID auctionId);
}
