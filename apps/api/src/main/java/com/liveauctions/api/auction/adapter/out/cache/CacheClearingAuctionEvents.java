package com.liveauctions.api.auction.adapter.out.cache;

import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Bid;

/**
 * Clears the cache and then lets the event go out. In the other order, a screen that reads again because of
 * the event could still get the old answer (GPW-227, decision 5).
 */
class CacheClearingAuctionEvents implements AuctionEvents {

    private final AuctionCache cache;
    private final AuctionEvents next;

    CacheClearingAuctionEvents(AuctionCache cache, AuctionEvents next) {
        this.cache = cache;
        this.next = next;
    }

    @Override
    public void bidAccepted(Auction auction, Bid bid) {
        cache.changed(auction.id());
        next.bidAccepted(auction, bid);
    }

    @Override
    public void auctionPublished(Auction auction) {
        cache.changed(auction.id());
        next.auctionPublished(auction);
    }

    /** Also after each change of the payment: AuctionStatusNotifier sends the same event. */
    @Override
    public void auctionClosed(Auction auction) {
        cache.changed(auction.id());
        next.auctionClosed(auction);
    }
}
