package com.liveauctions.api.auction.application.port.in;

import com.liveauctions.api.auction.domain.Auction;
import java.util.UUID;

/** Keeps the open auctions ready for the search by meaning (GPW-153). */
public interface IndexAuctionsUseCase {

    void add(Auction auction);

    void remove(UUID auctionId);

    /** Repairs what add and remove missed. */
    void addAllOpen();
}
