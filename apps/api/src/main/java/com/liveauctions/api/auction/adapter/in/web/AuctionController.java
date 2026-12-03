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

/** Inbound MVC adapter: translates HTTP into use case calls and domain objects into JSON. */
@RestController
@RequestMapping("/api/auctions")
class AuctionController {

    private final ListAuctionsUseCase listAuctions;
    private final GetAuctionUseCase getAuction;

    AuctionController(ListAuctionsUseCase listAuctions, GetAuctionUseCase getAuction) {
        this.listAuctions = listAuctions;
        this.getAuction = getAuction;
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
}