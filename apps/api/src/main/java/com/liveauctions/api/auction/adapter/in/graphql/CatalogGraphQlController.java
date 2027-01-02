package com.liveauctions.api.auction.adapter.in.graphql;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toSet;

import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.application.port.in.BidFilter;
import com.liveauctions.api.auction.application.port.in.GetAuctionUseCase;
import com.liveauctions.api.auction.application.port.in.LatestBidsUseCase;
import com.liveauctions.api.auction.application.port.in.ListAuctionsUseCase;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.Category;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.dataloader.DataLoader;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.execution.BatchLoaderRegistry;
import org.springframework.stereotype.Controller;
import reactor.core.publisher.Mono;

/**
 * The queries of graphql/catalog.graphqls (GPW-156), with the use cases of REST. GraphQL reads the fields from the
 * domain records by their names, and gives only the ones that the schema has.
 */
@Controller
class CatalogGraphQlController {

    private final ListAuctionsUseCase listAuctions;
    private final GetAuctionUseCase getAuction;
    private final LatestBidsUseCase latestBids;

    CatalogGraphQlController(ListAuctionsUseCase listAuctions, GetAuctionUseCase getAuction,
                             LatestBidsUseCase latestBids, BatchLoaderRegistry loaders) {
        this.listAuctions = listAuctions;
        this.getAuction = getAuction;
        this.latestBids = latestBids;
        loaders.<BidsOfAuction, List<Bid>>forName("bidsLoader")
                .registerMappedBatchLoader((wanted, environment) -> Mono.fromCallable(() -> load(wanted)));
    }

    @QueryMapping
    List<Auction> auctions(@Argument AuctionStatus status, @Argument Category category, @Argument String q) {
        return listAuctions.list(new AuctionFilter(status, category, q));
    }

    @QueryMapping
    Auction auction(@Argument UUID id) {
        return getAuction.get(id);
    }

    /** It only takes note of what it needs: load() gets the notes of all the auctions together. */
    @SchemaMapping
    CompletableFuture<List<Bid>> bids(Auction auction, @Argument UUID bidderId, @Argument int first,
                                      DataLoader<BidsOfAuction, List<Bid>> bidsLoader) {
        return bidsLoader.load(new BidsOfAuction(auction.id(), new BidFilter(bidderId, first)));
    }

    /** One query for each different filter, not for each auction. */
    private Map<BidsOfAuction, List<Bid>> load(Set<BidsOfAuction> wanted) {
        Map<BidFilter, Set<UUID>> auctionsByFilter = wanted.stream()
                .collect(groupingBy(BidsOfAuction::filter, mapping(BidsOfAuction::auctionId, toSet())));
        Map<BidsOfAuction, List<Bid>> found = new HashMap<>();
        auctionsByFilter.forEach((filter, auctions) -> latestBids.latestBids(auctions, filter)
                .forEach((auction, bids) -> found.put(new BidsOfAuction(auction, filter), bids)));
        return found;
    }

    /** With only the auction as the key, two "bids" of one query with other arguments would get the same answer. */
    record BidsOfAuction(UUID auctionId, BidFilter filter) {
    }
}
