package com.liveauctions.api.auction.application.port.in;

import com.liveauctions.api.auction.domain.Auction;
import java.util.UUID;

/**
 * Reads an auction on the command side, for code that has just written it: the answer always has the
 * latest change. Screens use GetAuctionUseCase (ADR-0007).
 */
public interface CurrentAuctionUseCase {

    Auction current(UUID id);
}
