package com.liveauctions.api.auction.adapter.out.realtime;

import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Bid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

/** Outbound adapter: implements the AuctionEvents port by publishing STOMP messages. */
@Component
class StompAuctionEvents implements AuctionEvents {

    private static final Logger log = LoggerFactory.getLogger(StompAuctionEvents.class);

    private final SimpMessagingTemplate messaging;

    StompAuctionEvents(SimpMessagingTemplate messaging) {
        this.messaging = messaging;
    }

    @Override
    public void bidAccepted(Auction auction, Bid bid) {
        String topic = "/topic/auctions/" + auction.id();
        try {
            messaging.convertAndSend(topic + "/price", PriceEvent.of(auction));
            messaging.convertAndSend(topic + "/bids", BidEvent.of(auction, bid));
        } catch (MessagingException e) {
            // The bid is already saved; clients catch up with GET /api/auctions/{id} when they reconnect.
            log.warn("Could not publish the events of auction {}", auction.id(), e);
        }
    }

    @Override
    public void auctionClosed(Auction auction) {
        try {
            messaging.convertAndSend("/topic/auctions/" + auction.id() + "/status", StatusEvent.of(auction));
        } catch (MessagingException e) {
            // The close is already saved; clients catch up with GET /api/auctions/{id} when they reconnect.
            log.warn("Could not publish the status of auction {}", auction.id(), e);
        }
    }
}