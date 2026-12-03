package com.liveauctions.api.auction.adapter;

import com.liveauctions.api.auction.application.AuctionService;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the framework-free application layer into Spring. */
@Configuration
class AuctionConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    AuctionService auctionService(AuctionRepository auctionRepository, Clock clock) {
        return new AuctionService(auctionRepository, clock);
    }
}