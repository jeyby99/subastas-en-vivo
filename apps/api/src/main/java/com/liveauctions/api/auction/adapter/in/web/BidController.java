package com.liveauctions.api.auction.adapter.in.web;

import com.liveauctions.api.auction.application.port.in.BidHistoryUseCase;
import com.liveauctions.api.auction.application.port.in.BidPlacement;
import com.liveauctions.api.auction.application.port.in.PlaceBidUseCase;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Inbound MVC adapter for bids: HTTP in, use case call, JSON out. */
@RestController
@RequestMapping("/api/auctions/{id}/bids")
class BidController {

    private final PlaceBidUseCase placeBid;
    private final BidHistoryUseCase bidHistory;

    BidController(PlaceBidUseCase placeBid, BidHistoryUseCase bidHistory) {
        this.placeBid = placeBid;
        this.bidHistory = bidHistory;
    }

    @GetMapping
    List<BidResponse> history(@PathVariable("id") UUID auctionId) {
        return bidHistory.history(auctionId).stream().map(BidResponse::from).toList();
    }

    /**
     * Only buyers get here (SecurityConfiguration); the bidder is the user in the token.
     * The header is optional for Spring so a missing key gets our 400 VALIDATION_ERROR, not a generic one.
     */
    @PostMapping
    ResponseEntity<BidResponse> place(@PathVariable("id") UUID auctionId,
                                      @AuthenticationPrincipal Jwt jwt,
                                      @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
                                      @RequestBody NewBidRequest request) {
        BidPlacement placement = placeBid.place(auctionId, UUID.fromString(jwt.getSubject()),
                request.toNewBid(idempotencyKey));
        HttpStatus status = placement.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(BidResponse.from(placement.bid()));
    }
}