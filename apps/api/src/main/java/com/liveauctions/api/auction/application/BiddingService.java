package com.liveauctions.api.auction.application;

import com.liveauctions.api.auction.application.port.in.BidPlacement;
import com.liveauctions.api.auction.application.port.in.PlaceBidUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.application.port.out.BidRepository;
import com.liveauctions.api.auction.application.port.out.BidderCards;
import com.liveauctions.api.auction.application.port.out.RejectedBids;
import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.auction.application.port.out.UnpaidPurchases;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionNotFoundException;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.BidRejectedException;
import com.liveauctions.api.auction.domain.CardRequiredException;
import com.liveauctions.api.auction.domain.IdempotencyKeyReusedException;
import com.liveauctions.api.auction.domain.NewBid;
import com.liveauctions.api.auction.domain.PaymentPendingException;
import com.liveauctions.api.auction.domain.RejectedBid;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Placing a bid (ADR-0002). Lock, idempotency check, rules and save run in one
 * transaction, so two buyers can never both win the same price. Events go out after commit.
 * A bid that breaks a rule leaves its record in another transaction (GPW-80), because its own one is undone.
 */
public class BiddingService implements PlaceBidUseCase {

    private static final System.Logger LOG = System.getLogger(BiddingService.class.getName());

    private final AuctionRepository auctions;
    private final BidRepository bids;
    private final UnpaidPurchases unpaid;
    private final BidderCards cards;
    private final RejectedBids rejected;
    private final Transactions transactions;
    private final AuctionEvents events;
    private final Clock clock;

    public BiddingService(AuctionRepository auctions, BidRepository bids, UnpaidPurchases unpaid,
                          BidderCards cards, RejectedBids rejected, Transactions transactions,
                          AuctionEvents events, Clock clock) {
        this.auctions = auctions;
        this.bids = bids;
        this.unpaid = unpaid;
        this.cards = cards;
        this.rejected = rejected;
        this.transactions = transactions;
        this.events = events;
        this.clock = clock;
    }

    @Override
    public BidPlacement place(UUID auctionId, UUID bidderId, NewBid newBid) {
        BidPlacement placement;
        try {
            placement = transactions.inTransaction(() -> placeLocked(auctionId, bidderId, newBid));
        } catch (BidRejectedException e) {
            record(auctionId, bidderId, newBid, e);
            throw e;
        }
        // inTransaction has returned, so the bid is committed: clients never see a bid that could roll back.
        if (!placement.replayed()) {
            events.bidAccepted(placement.auction(), placement.bid());
        }
        return placement;
    }

    /** A record that fails never changes the answer of the bidder. */
    private void record(UUID auctionId, UUID bidderId, NewBid newBid, BidRejectedException rejection) {
        RejectedBid bid = new RejectedBid(UUID.randomUUID(), auctionId, bidderId, newBid.amount(), rejection.reason(),
                clock.instant());
        try {
            transactions.inTransaction(() -> {
                rejected.save(bid);
                return null;
            });
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.ERROR, "The record of a rejected bid was not saved: auction " + auctionId
                    + ", user " + bidderId + ", " + rejection.reason(), e);
            return;
        }
        events.bidRejected(bid);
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

        unpaid.firstUnpaidAuction(bidderId).ifPresent(unpaidAuction -> {
            throw new PaymentPendingException(unpaidAuction);
        });
        Instant now = clock.instant();
        auction.requireAcceptsBid(bidderId, newBid.amount(), now);
        // Last: nobody is asked for a card for a bid that this auction would refuse anyway.
        if (cards.mustRegister(bidderId)) {
            throw new CardRequiredException();
        }
        Bid bid = bids.accept(auction, bidderId, newBid, now);
        Auction updated = auctions.findById(auctionId).orElseThrow();
        return new BidPlacement(bid, updated, false);
    }
}