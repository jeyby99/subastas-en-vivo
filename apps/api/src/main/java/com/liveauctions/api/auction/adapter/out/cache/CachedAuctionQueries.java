package com.liveauctions.api.auction.adapter.out.cache;

import com.liveauctions.api.auction.adapter.out.cache.AuctionCache.Found;
import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.application.port.in.BidFilter;
import com.liveauctions.api.auction.application.port.out.AuctionQueries;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.shared.web.ReadSources;
import com.liveauctions.api.shared.web.ReadSources.Source;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import tools.jackson.core.type.TypeReference;

/**
 * The query side with a cache in front (ADR-0007): Valkey, then the replica. Just after a change, or
 * without Valkey, it reads the primary, because nothing says whether the replica already has that change.
 */
class CachedAuctionQueries implements AuctionQueries {

    private static final TypeReference<Auction> AUCTION = new TypeReference<>() { };
    private static final TypeReference<List<Auction>> AUCTIONS = new TypeReference<>() { };
    private static final TypeReference<List<Bid>> BIDS = new TypeReference<>() { };

    private final AuctionCache cache;
    private final AuctionQueries replicaFirst;
    private final AuctionQueries primary;
    private final ReadSources sources;

    CachedAuctionQueries(AuctionCache cache, AuctionQueries replicaFirst, AuctionQueries primary, ReadSources sources) {
        this.cache = cache;
        this.replicaFirst = replicaFirst;
        this.primary = primary;
        this.sources = sources;
    }

    /**
     * A search with text is not saved: each text is another list, so one person could fill the memory. Its key
     * could also be the one of another list, because the text "null" and no text are written in the same way.
     */
    @Override
    public List<Auction> search(AuctionFilter filter) {
        if (filter.q() != null) {
            return ask(cache.readPrimary(AuctionCache.LISTS), queries -> queries.search(filter));
        }
        return read(AuctionCache.LISTS, filter.toString(), AUCTIONS, queries -> queries.search(filter));
    }

    /** An auction that does not exist is not saved: anyone could fill the memory with invented ids. */
    @Override
    public Optional<Auction> findById(UUID id) {
        return Optional.ofNullable(read(AuctionCache.auction(id), "auction", AUCTION,
                queries -> queries.findById(id).orElse(null)));
    }

    @Override
    public List<Bid> history(UUID auctionId) {
        return read(AuctionCache.auction(auctionId), "bids", BIDS, queries -> queries.history(auctionId));
    }

    /** Not saved, as a search with text: each person and each number of bids is another answer (GPW-156). */
    @Override
    public List<Bid> latestBids(Set<UUID> auctionIds, BidFilter filter) {
        return ask(cache.readPrimary(AuctionCache.LISTS), queries -> queries.latestBids(auctionIds, filter));
    }

    private <T> T read(String key, String answer, TypeReference<T> type, Function<AuctionQueries, T> query) {
        Found<T> found = cache.find(key, answer, type);
        if (found.value() != null) {
            sources.answeredBy(Source.CACHE);
            return found.value();
        }
        T value = ask(found.readPrimary(), query);
        if (value != null) {
            cache.save(key, answer, value, found.changed());
        }
        return value;
    }

    private <T> T ask(boolean readPrimary, Function<AuctionQueries, T> query) {
        if (!readPrimary) {
            return query.apply(replicaFirst); // it says itself which database answered
        }
        T value = query.apply(primary);
        sources.answeredBy(Source.PRIMARY);
        return value;
    }
}
