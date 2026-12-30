package com.liveauctions.api.auction.adapter;

import com.liveauctions.api.auction.application.AuctionCommandService;
import com.liveauctions.api.auction.application.AuctionQueryService;
import com.liveauctions.api.auction.application.port.out.AuctionQueries;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import java.time.Clock;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import com.liveauctions.api.auction.application.BiddingService;
import com.liveauctions.api.auction.application.ClosingService;
import com.liveauctions.api.auction.application.StaffAuctionService;
import com.liveauctions.api.auction.application.port.out.BidRepository;
import com.liveauctions.api.auction.application.port.out.ClosingNotices;
import com.liveauctions.api.auction.application.port.out.RejectedBids;
import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.auction.application.port.out.UnpaidPurchases;
import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.auction.application.port.out.StaffAuctions;
import com.liveauctions.api.auction.application.port.out.WinnerPayments;

/** Wires the framework-free application layer into Spring. */
@Configuration
class AuctionConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    AuctionCommandService auctionCommandService(AuctionRepository auctionRepository, Transactions transactions,
                                                AuctionEvents events, Clock clock) {
        return new AuctionCommandService(auctionRepository, transactions, events, clock);
    }

    @Bean
    AuctionQueryService auctionQueryService(AuctionQueries auctionQueries) {
        return new AuctionQueryService(auctionQueries);
    }

    @Bean
    StaffAuctionService staffAuctionService(StaffAuctions staffAuctions) {
        return new StaffAuctionService(staffAuctions);
    }

    @Bean
    BiddingService biddingService(AuctionRepository auctionRepository, BidRepository bidRepository,
                                  UnpaidPurchases unpaid, RejectedBids rejected, Transactions transactions,
                                  AuctionEvents events, Clock clock) {
        return new BiddingService(auctionRepository, bidRepository, unpaid, rejected, transactions, events, clock);
    }

    @Bean
    ClosingService closingService(AuctionRepository auctionRepository, BidRepository bidRepository,
                                  Transactions transactions, AuctionEvents events, Clock clock,
                                  WinnerPayments payments, List<ClosingNotices> notices) {
        return new ClosingService(auctionRepository, bidRepository, transactions, events, clock, payments, notices);
    }
}