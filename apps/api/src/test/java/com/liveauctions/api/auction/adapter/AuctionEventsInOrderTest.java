package com.liveauctions.api.auction.adapter;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.BidRejection;
import com.liveauctions.api.auction.domain.BidStatus;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.RejectedBid;
import com.liveauctions.api.auction.domain.Seller;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** GPW-149: the cache, then the screens, then the audit trail, and a failure in one does not stop the next. */
class AuctionEventsInOrderTest {

    private static final Instant NOW = Instant.parse("2026-12-28T15:00:00Z");
    private static final Auction AUCTION = new Auction(UUID.randomUUID(), new Seller(UUID.randomUUID(), "Ana", "Quito"),
            "Vintage camera", null, Category.CAMERAS, null, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ONE, 0, null,
            null, AuctionStatus.OPEN, NOW, 1, NOW);
    private static final Bid BID = new Bid(UUID.randomUUID(), AUCTION.id(), UUID.randomUUID(), "Luis", BigDecimal.TEN,
            BidStatus.ACCEPTED, "key-1", NOW);
    private static final RejectedBid REJECTED = new RejectedBid(UUID.randomUUID(), AUCTION.id(), UUID.randomUUID(),
            BigDecimal.ONE, BidRejection.BID_TOO_LOW, NOW);

    private final List<String> told = new ArrayList<>();

    @Test
    void theCacheIsClearBeforeTheScreensAreTold() {
        AuctionEvents events = new AuctionConfiguration().auctionEvents(Optional.of(new Listener("cache")),
                new Listener("screens"), Optional.of(new Listener("audit")), Optional.of(new Listener("search")));

        events.auctionPublished(AUCTION);
        events.bidAccepted(AUCTION, BID);
        events.bidRejected(REJECTED);
        events.auctionClosed(AUCTION);

        assertThat(told).containsExactly("cache published", "screens published", "audit published",
                "search published", "cache bid", "screens bid", "audit bid", "search bid", "cache rejected",
                "screens rejected", "audit rejected", "search rejected",
                "cache closed", "screens closed", "audit closed", "search closed");
    }

    @Test
    void withoutTheOptionalServicesOnlyTheScreensAreTold() {
        new AuctionConfiguration().auctionEvents(Optional.empty(), new Listener("screens"), Optional.empty(),
                        Optional.empty())
                .auctionClosed(AUCTION);

        assertThat(told).containsExactly("screens closed");
    }

    @Test
    void aFailureInOneDoesNotStopTheNext() {
        AuctionEvents broken = new Listener("cache") {
            @Override
            public void bidAccepted(Auction auction, Bid bid) {
                throw new IllegalStateException("simulated");
            }
        };

        new AuctionConfiguration().auctionEvents(Optional.of(broken), new Listener("screens"), Optional.empty(),
                        Optional.empty())
                .bidAccepted(AUCTION, BID);

        assertThat(told).containsExactly("screens bid");
    }

    private class Listener implements AuctionEvents {

        private final String name;

        Listener(String name) {
            this.name = name;
        }

        @Override
        public void auctionPublished(Auction auction) {
            told.add(name + " published");
        }

        @Override
        public void bidAccepted(Auction auction, Bid bid) {
            told.add(name + " bid");
        }

        @Override
        public void bidRejected(RejectedBid bid) {
            told.add(name + " rejected");
        }

        @Override
        public void auctionClosed(Auction auction) {
            told.add(name + " closed");
        }
    }
}
