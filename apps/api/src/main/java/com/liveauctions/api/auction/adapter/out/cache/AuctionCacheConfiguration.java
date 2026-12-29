package com.liveauctions.api.auction.adapter.out.cache;

import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.auction.application.port.out.AuctionQueries;
import com.liveauctions.api.shared.web.ReadSources;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/** With APP_VALKEY_URL, puts the cache in front of the queries and of the events. Without it, both stay as they are. */
@Configuration
@ConditionalOnExpression("!environment.getProperty('app.valkey.url', '').isBlank()")
class AuctionCacheConfiguration {

    @Bean
    AuctionCache auctionCache(@Value("${app.valkey.url}") String url, Clock clock) {
        return new AuctionCache(url, clock);
    }

    @Bean
    @Primary
    AuctionQueries cachedAuctionQueries(AuctionCache cache, ReadSources sources,
                                        @Qualifier("replicaFirstAuctionQueries") AuctionQueries replicaFirst,
                                        @Qualifier("auctionQueryAdapter") AuctionQueries primary) {
        return new CachedAuctionQueries(cache, replicaFirst, primary, sources);
    }

    @Bean
    @Primary
    AuctionEvents cacheClearingAuctionEvents(AuctionCache cache, @Qualifier("stompAuctionEvents") AuctionEvents events) {
        return new CacheClearingAuctionEvents(cache, events);
    }
}
