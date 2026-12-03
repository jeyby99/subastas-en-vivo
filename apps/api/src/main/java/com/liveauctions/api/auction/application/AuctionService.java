package com.liveauctions.api.auction.application;

import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.application.port.in.GetAuctionUseCase;
import com.liveauctions.api.auction.application.port.in.ListAuctionsUseCase;
import com.liveauctions.api.auction.application.port.in.PublishAuctionUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionNotFoundException;
import com.liveauctions.api.auction.domain.NewAuction;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * The auction use cases. It depends only on ports, never on Spring MVC or JPA,
 * so it is tested with an in-memory repository.
 */
public class AuctionService implements ListAuctionsUseCase, GetAuctionUseCase, PublishAuctionUseCase {

    private final AuctionRepository auctions;
    private final Clock clock;

    public AuctionService(AuctionRepository auctions, Clock clock) {
        this.auctions = auctions;
        this.clock = clock;
    }

    @Override
    public List<Auction> list(AuctionFilter filter) {
        return auctions.search(filter);
    }

    @Override
    public Auction get(UUID id) {
        return auctions.findById(id).orElseThrow(() -> new AuctionNotFoundException(id));
    }

    @Override
    public Auction publish(UUID sellerId, NewAuction newAuction) {
        newAuction.requireClosingAfter(clock.instant());
        return auctions.create(sellerId, newAuction);
    }
}