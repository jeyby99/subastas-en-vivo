package com.liveauctions.api.auction.adapter.out.realtime;

import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.shared.realtime.LiveMessages;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.MessagingException;
import org.springframework.stereotype.Component;

/** Outbound adapter: implements the AuctionEvents port by publishing STOMP messages. */
@Component
class StompAuctionEvents implements AuctionEvents {

    private static final Logger log = LoggerFactory.getLogger(StompAuctionEvents.class);

    private final LiveMessages messages;

    StompAuctionEvents(LiveMessages messages) {
        this.messages = messages;
    }

    @Override
    public void bidAccepted(Auction auction, Bid bid) {
        String topic = "/topic/auctions/" + auction.id();
        try {
            messages.send(topic + "/price", PriceEvent.of(auction));
            messages.send(topic + "/bids", BidEvent.of(auction, bid));
        } catch (MessagingException e) {
            // The bid is already saved; clients catch up with GET /api/auctions/{id} when they reconnect.
            log.warn("Could not publish the events of auction {}", auction.id(), e);
        }
    }

    @Override
    public void auctionClosed(Auction auction) {
        try {
            messages.send("/topic/auctions/" + auction.id() + "/status", StatusEvent.of(auction));
        } catch (MessagingException e) {
            // The close is already saved; clients catch up with GET /api/auctions/{id} when they reconnect.
            log.warn("Could not publish the status of auction {}", auction.id(), e);
        }
    }
}