package com.liveauctions.api.auction.application.port.out;

import java.util.UUID;

/** Tells who cannot bid because they have no verified card (BR-001, GPW-66). The payment module implements it. */
public interface BidderCards {

    /**
     * True when this user must register a card before the bid. Always false where nobody can register one.
     * Needs the caller's transaction.
     */
    boolean mustRegister(UUID userId);
}
