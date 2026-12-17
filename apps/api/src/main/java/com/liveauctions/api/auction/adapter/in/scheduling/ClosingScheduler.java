package com.liveauctions.api.auction.adapter.in.scheduling;

import com.liveauctions.api.auction.application.port.in.CloseAuctionUseCase;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Inbound adapter (GPW-130): the server clock, not a request, closes due auctions. It runs every
 * second by default (app.closing.interval), so an auction closes within two seconds of closesAt.
 * Set app.closing.enabled=false to turn it off.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "app.closing.enabled", havingValue = "true", matchIfMissing = true)
class ClosingScheduler {

    private final CloseAuctionUseCase closing;

    ClosingScheduler(CloseAuctionUseCase closing) {
        this.closing = closing;
    }

    /** fixedDelay: a slow run is never overlapped by the next one on this server. */
    @Scheduled(fixedDelayString = "${app.closing.interval:1s}")
    void closeDueAuctions() {
        closing.closeDueAuctions();
    }
}
