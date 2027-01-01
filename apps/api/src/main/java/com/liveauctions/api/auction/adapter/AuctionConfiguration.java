package com.liveauctions.api.auction.adapter;

import com.liveauctions.api.assistant.application.DailyLimit;
import com.liveauctions.api.assistant.application.PassageIndex;
import com.liveauctions.api.assistant.application.port.out.Embeddings;
import com.liveauctions.api.assistant.application.port.out.VectorStore;
import com.liveauctions.api.auction.application.AuctionCommandService;
import com.liveauctions.api.auction.application.AuctionQueryService;
import com.liveauctions.api.auction.application.AuditTrailService;
import com.liveauctions.api.auction.application.port.out.AuctionQueries;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.application.port.out.AuditTrail;
import com.liveauctions.api.auction.application.port.out.PaymentHistory;
import com.liveauctions.api.shared.mongodb.ConditionalOnMongoDb;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import com.liveauctions.api.auction.application.BiddingService;
import com.liveauctions.api.auction.application.ClosingService;
import com.liveauctions.api.auction.application.SearchByMeaningService;
import com.liveauctions.api.auction.application.StaffAuctionService;
import com.liveauctions.api.auction.application.SuggestItemTextService;
import com.liveauctions.api.auction.application.port.out.PhotoDescriber;
import com.liveauctions.api.auction.application.port.out.BidRepository;
import com.liveauctions.api.auction.application.port.out.ClosingNotices;
import com.liveauctions.api.auction.application.port.out.RejectedBids;
import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.auction.application.port.out.UnpaidPurchases;
import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.auction.application.port.out.StaffAuctions;
import com.liveauctions.api.auction.application.port.out.WinnerPayments;
import com.liveauctions.api.shared.assistant.ConditionalOnAssistant;

/** Wires the framework-free application layer into Spring. */
@Configuration
class AuctionConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * The order matters: the cache is clear before the screens hear about a change, because a screen may read
     * again at once (GPW-227, decision 5). The audit trail is last, so it never delays them (GPW-149).
     */
    @Bean
    @Primary
    AuctionEvents auctionEvents(@Qualifier("cacheClearingAuctionEvents") Optional<AuctionEvents> cache,
                                @Qualifier("stompAuctionEvents") AuctionEvents screens,
                                @Qualifier("auditingAuctionEvents") Optional<AuctionEvents> audit,
                                @Qualifier("auctionIndexer") Optional<AuctionEvents> search) {
        return new AuctionEventsInOrder(
                Stream.of(cache, Optional.of(screens), audit, search).flatMap(Optional::stream).toList());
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
    @ConditionalOnMongoDb
    AuditTrailService auditTrailService(AuctionRepository auctionRepository, PaymentHistory payments,
                                        AuditTrail trail) {
        return new AuditTrailService(auctionRepository, payments, trail);
    }

    @Bean
    @ConditionalOnAssistant
    SearchByMeaningService searchByMeaningService(AuctionQueryService auctions, Embeddings embeddings,
                                                  VectorStore vectors, DailyLimit limit, Clock clock) {
        return new SearchByMeaningService(auctions, new PassageIndex("auctions", embeddings, vectors), embeddings,
                limit, clock);
    }

    /** Without a provider it answers that it is not available (GPW-152). */
    @Bean
    SuggestItemTextService suggestItemTextService(Optional<PhotoDescriber> describer, DailyLimit limit) {
        return new SuggestItemTextService(describer, limit);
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