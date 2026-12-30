package com.liveauctions.api.auction.application;

import com.liveauctions.api.auction.application.port.in.CurrentAuctionUseCase;
import com.liveauctions.api.auction.application.port.in.Publication;
import com.liveauctions.api.auction.application.port.in.PublishAuctionUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionEvents;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.application.port.out.AuctionRepository.KeyedAuction;
import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionNotFoundException;
import com.liveauctions.api.auction.domain.IdempotencyKeyReusedException;
import com.liveauctions.api.auction.domain.InvalidAuctionException;
import com.liveauctions.api.auction.domain.NewAuction;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

/**
 * The commands of an auction (ADR-0007): everything here reads and writes the primary database.
 * It depends only on ports, so it is tested with an in-memory repository.
 */
public class AuctionCommandService implements PublishAuctionUseCase, CurrentAuctionUseCase {

    private static final int MAXIMUM_KEY_LENGTH = 100;

    private final AuctionRepository auctions;
    private final Transactions transactions;
    private final AuctionEvents events;
    private final Clock clock;

    public AuctionCommandService(AuctionRepository auctions, Transactions transactions, AuctionEvents events,
                                 Clock clock) {
        this.auctions = auctions;
        this.transactions = transactions;
        this.events = events;
        this.clock = clock;
    }

    @Override
    public Auction current(UUID id) {
        return auctions.findById(id).orElseThrow(() -> new AuctionNotFoundException(id));
    }

    @Override
    public Publication publish(UUID sellerId, NewAuction newAuction, String idempotencyKey) {
        String key = idempotencyKey == null || idempotencyKey.isBlank() ? null : idempotencyKey.strip();
        if (key != null && key.length() > MAXIMUM_KEY_LENGTH) {
            throw new InvalidAuctionException("idempotencyKey",
                    "The Idempotency-Key header must have between 1 and 100 characters.");
        }
        String fingerprint = key == null ? null : newAuction.fingerprint();
        Publication publication = transactions.inTransaction(() -> {
            // The key is checked before the clock, so a retry after closesAt still gets the first auction.
            Optional<KeyedAuction> first = key == null ? Optional.empty()
                    : auctions.lockSellerAndFindByKey(sellerId, key);
            if (first.isPresent()) {
                if (!first.get().fingerprint().equals(fingerprint)) {
                    throw new IdempotencyKeyReusedException();
                }
                return new Publication(first.get().auction(), true);
            }
            newAuction.requireClosingAfter(clock.instant());
            return new Publication(auctions.create(sellerId, newAuction, key, fingerprint), false);
        });
        // inTransaction has returned, so the auction is committed.
        if (!publication.replayed()) {
            events.auctionPublished(publication.auction());
        }
        return publication;
    }
}
