package com.liveauctions.api.auction.application.port.in;

import com.liveauctions.api.auction.domain.Auction;
import java.util.List;

/** Public list of auctions, the ones closing soonest first. */
public interface ListAuctionsUseCase {

    List<Auction> list(AuctionFilter filter);
}