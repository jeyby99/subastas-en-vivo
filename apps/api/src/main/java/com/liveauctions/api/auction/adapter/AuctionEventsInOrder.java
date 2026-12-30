package com.liveauctions.api.auction.adapter;

import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Bid;
import java.util.List;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Tells each listener in turn (GPW-149). The operation is already saved, so a failure in one does not stop the next. */
class AuctionEventsInOrder implements AuctionEvents {

    private static final Logger log = LoggerFactory.getLogger(AuctionEventsInOrder.class);

    private final List<AuctionEvents> listeners;

    AuctionEventsInOrder(List<AuctionEvents> listeners) {
        this.listeners = listeners;
    }

    @Override
    public void bidAccepted(Auction auction, Bid bid) {
        tellEach(auction, listener -> listener.bidAccepted(auction, bid));
    }

    @Override
    public void auctionPublished(Auction auction) {
        tellEach(auction, listener -> listener.auctionPublished(auction));
    }

    @Override
    public void auctionClosed(Auction auction) {
        tellEach(auction, listener -> listener.auctionClosed(auction));
    }

    private void tellEach(Auction auction, Consumer<AuctionEvents> event) {
        for (AuctionEvents listener : listeners) {
            try {
                event.accept(listener);
            } catch (RuntimeException e) {
                log.warn("{} did not get an event of auction {}", listener.getClass().getSimpleName(), auction.id(), e);
            }
        }
    }
}
