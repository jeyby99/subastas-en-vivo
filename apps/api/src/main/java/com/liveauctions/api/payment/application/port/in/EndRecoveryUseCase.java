package com.liveauctions.api.payment.application.port.in;

/** Closes without a sale the auctions that nobody paid in 24 hours (GPW-89). */
public interface EndRecoveryUseCase {

    /** Closes every auction whose window ended and that has no charge in progress. Returns how many. */
    int closeUnpaidAuctions();
}
