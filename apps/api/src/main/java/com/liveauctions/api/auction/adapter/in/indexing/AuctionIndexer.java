package com.liveauctions.api.auction.adapter.in.indexing;

import com.liveauctions.api.auction.application.port.in.IndexAuctionsUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.shared.assistant.AssistantWorker;
import com.liveauctions.api.shared.assistant.ConditionalOnAssistant;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Inbound adapter (GPW-153): what happens to an auction changes the search by meaning, in the background. */
@Component
@ConditionalOnAssistant
class AuctionIndexer implements AuctionEvents {

    private final IndexAuctionsUseCase index;
    private final AssistantWorker worker;

    AuctionIndexer(IndexAuctionsUseCase index, AssistantWorker worker) {
        this.index = index;
        this.worker = worker;
    }

    /** Not before: another thread cannot use the application while Spring is still building it. */
    @EventListener(ApplicationReadyEvent.class)
    void start() {
        worker.repeat("prepare the open auctions", index::addAllOpen);
    }

    @Override
    public void auctionPublished(Auction auction) {
        worker.soon("prepare auction " + auction.id(), () -> index.add(auction));
    }

    /** A bid does not change the texts of the item. */
    @Override
    public void bidAccepted(Auction auction, Bid bid) {
    }

    @Override
    public void auctionClosed(Auction auction) {
        worker.soon("forget auction " + auction.id(), () -> index.remove(auction.id()));
    }
}
