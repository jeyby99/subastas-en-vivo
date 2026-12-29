package com.liveauctions.api.auction.adapter.out.cache;

import com.liveauctions.api.auction.adapter.out.cache.AuctionCache.Found;
import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.application.port.out.AuctionQueries;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.shared.web.ReadSources;
import com.liveauctions.api.shared.web.ReadSources.Source;
import java.util.List;
import java.util.Optional;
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

    @Override
    public List<Auction> search(AuctionFilter filter) {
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

    private <T> T read(String key, String answer, TypeReference<T> type, Function<AuctionQueries, T> query) {
        Found<T> found = cache.find(key, answer, type);
        if (found.value() != null) {
            sources.answeredBy(Source.CACHE);
            return found.value();
        }
        T value;
        if (found.readPrimary()) {
            value = query.apply(primary);
            sources.answeredBy(Source.PRIMARY);
        } else {
            value = query.apply(replicaFirst); // it says itself which database answered
        }
        if (value != null) {
            cache.save(key, answer, value, found.changed());
        }
        return value;
    }
}
