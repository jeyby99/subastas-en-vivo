package com.liveauctions.api.auction.adapter.out.cache;

import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Bid;

/** Clears the cache after each change. AuctionConfiguration calls it before the screens. */
class CacheClearingAuctionEvents implements AuctionEvents {

    private final AuctionCache cache;

    CacheClearingAuctionEvents(AuctionCache cache) {
        this.cache = cache;
    }

    @Override
    public void bidAccepted(Auction auction, Bid bid) {
        cache.changed(auction.id());
    }

    @Override
    public void auctionPublished(Auction auction) {
        cache.changed(auction.id());
    }

    /** Also after each change of the payment: AuctionStatusNotifier sends the same event. */
    @Override
    public void auctionClosed(Auction auction) {
        cache.changed(auction.id());
    }
}
