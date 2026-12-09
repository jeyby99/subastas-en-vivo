package com.liveauctions.api.auction.adapter.out.persistence;

import com.liveauctions.api.auction.application.port.out.BidRepository;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Bid;
import com.liveauctions.api.auction.domain.BidStatus;
import com.liveauctions.api.auction.domain.NewBid;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Outbound adapter: implements the BidRepository port with JPA and PostgreSQL. */
@Component
class BidPersistenceAdapter implements BidRepository {

    private final AuctionJpaRepository auctions;
    private final BidJpaRepository bids;
    private final UserJpaRepository users;

    BidPersistenceAdapter(AuctionJpaRepository auctions, BidJpaRepository bids, UserJpaRepository users) {
        this.auctions = auctions;
        this.bids = bids;
        this.users = users;
    }

    /** MANDATORY: a lock outside a transaction would be released at once, so fail fast instead. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Auction> lockAuction(UUID auctionId) {
        return auctions.lockById(auctionId).map(AuctionEntity::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Bid> findRetry(UUID auctionId, UUID bidderId, String idempotencyKey) {
        return bids.findRetry(auctionId, bidderId, idempotencyKey).map(BidEntity::toDomain);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Bid accept(Auction auction, UUID bidderId, NewBid newBid, Instant now) {
        bids.findFirstByAuctionIdAndStatus(auction.id(), BidStatus.ACCEPTED)
                .ifPresent(BidEntity::outbid);
        BidEntity bid = bids.save(
                BidEntity.accepted(auction.id(), users.getReferenceById(bidderId), newBid, now));
        // The row locked by lockAuction is already managed; JPA writes the changes at commit.
        auctions.getReferenceById(auction.id()).applyBid(bidderId, newBid.amount());
        return bid.toDomain();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void close(Auction auction) {
        UUID winningBidId = null;
        for (BidEntity bid : bids.findByAuctionId(auction.id())) {
            if (bid.isAccepted()) {
                bid.win();
                winningBidId = bid.getId();
            } else {
                bid.lose();
            }
        }
        // Bids are written first: the winner_bid_id foreign key points at a bid of this auction.
        bids.flush();
        // The row locked by lockAuction is already managed; JPA writes the changes at commit.
        auctions.getReferenceById(auction.id()).close(winningBidId, auction.outcomeWhenClosed());
    }

    @Override
    @Transactional(readOnly = true)
    public List<Bid> history(UUID auctionId) {
        return bids.history(auctionId).stream().map(BidEntity::toDomain).toList();
    }
}