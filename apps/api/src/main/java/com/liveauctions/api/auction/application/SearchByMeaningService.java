package com.liveauctions.api.auction.application;

import com.liveauctions.api.assistant.application.DailyLimit;
import com.liveauctions.api.assistant.application.PassageIndex;
import com.liveauctions.api.assistant.application.port.out.Embeddings;
import com.liveauctions.api.assistant.domain.InvalidTextException;
import com.liveauctions.api.assistant.domain.Passage;
import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.application.port.in.IndexAuctionsUseCase;
import com.liveauctions.api.auction.application.port.in.ListAuctionsUseCase;
import com.liveauctions.api.auction.application.port.in.SearchByMeaningUseCase;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionStatus;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The search by meaning (GPW-153). The vector database only says which auctions are the closest: the auctions
 * themselves, with their price and status, always come from the auction queries.
 */
public class SearchByMeaningService implements SearchByMeaningUseCase, IndexAuctionsUseCase {

    static final int RESULTS = 10;
    static final int MAXIMUM_LENGTH = 200;

    private final ListAuctionsUseCase auctions;
    private final PassageIndex index;
    private final Embeddings embeddings;
    private final DailyLimit limit;
    private final Clock clock;

    public SearchByMeaningService(ListAuctionsUseCase auctions, PassageIndex index, Embeddings embeddings,
                                  DailyLimit limit, Clock clock) {
        this.auctions = auctions;
        this.index = index;
        this.embeddings = embeddings;
        this.limit = limit;
        this.clock = clock;
    }

    @Override
    public List<Auction> search(UUID userId, String text) {
        String wanted = InvalidTextException.require("text", text, MAXIMUM_LENGTH);
        limit.use(userId);
        float[] meaning = embeddings.ofSearch(wanted);
        Map<String, Auction> open = open();
        return index.closest(open.keySet(), meaning, RESULTS).stream().map(match -> open.get(match.id())).toList();
    }

    @Override
    public void add(Auction auction) {
        index.add(List.of(passage(auction)));
    }

    @Override
    public void remove(UUID auctionId) {
        index.remove(auctionId.toString());
    }

    @Override
    public void addAllOpen() {
        index.replaceWith(open().values().stream().map(SearchByMeaningService::passage).toList());
    }

    /** By id. The list can say that an auction is open for a moment after its closing time. */
    private Map<String, Auction> open() {
        Instant now = clock.instant();
        Map<String, Auction> open = new LinkedHashMap<>();
        for (Auction auction : auctions.list(new AuctionFilter(AuctionStatus.OPEN, null, null))) {
            if (auction.isOpenAt(now)) {
                open.put(auction.id().toString(), auction);
            }
        }
        return open;
    }

    /** Only the public texts of the item: nothing about the seller goes to the provider. */
    private static Passage passage(Auction auction) {
        return new Passage(auction.id().toString(), auction.title(), auction.description());
    }
}
