package com.liveauctions.api.auction.application;

import com.liveauctions.api.auction.application.port.in.BidHistoryUseCase;
import com.liveauctions.api.auction.application.port.in.BidPlacement;
import com.liveauctions.api.auction.application.port.in.PlaceBidUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.application.port.out.BidRepository;
import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionNotFoundException;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.IdempotencyKeyReusedException;
import com.liveauctions.api.auction.domain.NewBid;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The bidding use cases (ADR-0002). Lock, idempotency check, rules and save run in one
 * transaction, so two buyers can never both win the same price. Events go out after commit.
 */
public class BiddingService implements PlaceBidUseCase, BidHistoryUseCase {

    private final AuctionRepository auctions;
    private final BidRepository bids;
    private final Transactions transactions;
    private final AuctionEvents events;
    private final Clock clock;

    public BiddingService(AuctionRepository auctions, BidRepository bids, Transactions transactions,
                          AuctionEvents events, Clock clock) {
        this.auctions = auctions;
        this.bids = bids;
        this.transactions = transactions;
        this.events = events;
        this.clock = clock;
    }

    @Override
    public BidPlacement place(UUID auctionId, UUID bidderId, NewBid newBid) {
        BidPlacement placement = transactions.inTransaction(() -> placeLocked(auctionId, bidderId, newBid));
        // inTransaction has returned, so the bid is committed: clients never see a bid that could roll back.
        if (!placement.replayed()) {
            events.bidAccepted(placement.auction(), placement.bid());
        }
        return placement;
    }

    private BidPlacement placeLocked(UUID auctionId, UUID bidderId, NewBid newBid) {
        Auction auction = bids.lockAuction(auctionId)
                .orElseThrow(() -> new AuctionNotFoundException(auctionId));

        Optional<Bid> retry = bids.findRetry(auctionId, bidderId, newBid.idempotencyKey());
        if (retry.isPresent()) {
            // compareTo: 105 and 105.00 are the same amount (GPW-229).
            if (retry.get().amount().compareTo(newBid.amount()) != 0) {
                throw new IdempotencyKeyReusedException();
            }
            return new BidPlacement(retry.get(), auction, true);
        }

        Instant now = clock.instant();
        auction.requireAcceptsBid(bidderId, newBid.amount(), now);
        Bid bid = bids.accept(auction, bidderId, newBid, now);
        Auction updated = auctions.findById(auctionId).orElseThrow();
        return new BidPlacement(bid, updated, false);
    }

    @Override
    public List<Bid> history(UUID auctionId) {
        if (auctions.findById(auctionId).isEmpty()) {
            throw new AuctionNotFoundException(auctionId);
        }
        return bids.history(auctionId);
    }
}