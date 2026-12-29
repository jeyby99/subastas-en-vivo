package com.liveauctions.api.auction.adapter.in.web;

import com.liveauctions.api.auction.application.port.in.AuctionFilter;
import com.liveauctions.api.auction.application.port.in.GetAuctionUseCase;
import com.liveauctions.api.auction.application.port.in.ListAuctionsUseCase;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Category;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.liveauctions.api.auction.application.port.in.Publication;
import com.liveauctions.api.auction.application.port.in.PublishAuctionUseCase;
import com.liveauctions.api.auction.domain.Auction;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

/** Inbound MVC adapter: translates HTTP into use case calls and domain objects into JSON. */
@RestController
@RequestMapping("/api/auctions")
class AuctionController {

    private final ListAuctionsUseCase listAuctions;
    private final GetAuctionUseCase getAuction;
    private final PublishAuctionUseCase publishAuction;

    AuctionController(ListAuctionsUseCase listAuctions, GetAuctionUseCase getAuction,
                      PublishAuctionUseCase publishAuction) {
        this.listAuctions = listAuctions;
        this.getAuction = getAuction;
        this.publishAuction = publishAuction;
    }

    @GetMapping
    List<AuctionResponse> list(@RequestParam(required = false) AuctionStatus status,
                               @RequestParam(required = false) Category category,
                               @RequestParam(required = false) String q) {
        return listAuctions.list(new AuctionFilter(status, category, q))
                .stream()
                .map(AuctionResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    AuctionResponse get(@PathVariable UUID id) {
        return AuctionResponse.from(getAuction.get(id));
    }

        /** Only sellers get here (SecurityConfiguration); the seller is the user in the token. */
    @PostMapping
    ResponseEntity<AuctionResponse> publish(@AuthenticationPrincipal Jwt jwt,
                                            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
                                            @RequestBody NewAuctionRequest request) {
        Publication publication = publishAuction.publish(UUID.fromString(jwt.getSubject()), request.toNewAuction(),
                idempotencyKey);
        Auction auction = publication.auction();
        // A retry with the same Idempotency-Key gets the first auction with 200, as a retried bid (GPW-229).
        if (publication.replayed()) {
            return ResponseEntity.ok(AuctionResponse.from(auction));
        }
        return ResponseEntity.created(URI.create("/api/auctions/" + auction.id()))
                .body(AuctionResponse.from(auction));
    }
}