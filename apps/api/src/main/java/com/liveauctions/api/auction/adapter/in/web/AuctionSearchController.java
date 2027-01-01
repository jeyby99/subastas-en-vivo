package com.liveauctions.api.auction.adapter.in.web;

import com.liveauctions.api.assistant.domain.AssistantUnavailableException;
import com.liveauctions.api.auction.application.port.in.SearchByMeaningUseCase;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** The search by meaning (GPW-153). It is a POST, so the text of a person is never in an address or an access log. */
@RestController
class AuctionSearchController {

    record AuctionSearchRequest(String text) {
    }

    /** Empty without the settings of the assistant. */
    private final Optional<SearchByMeaningUseCase> search;

    AuctionSearchController(Optional<SearchByMeaningUseCase> search) {
        this.search = search;
    }

    @PostMapping("/api/assistant/auction-search")
    List<AuctionResponse> search(@AuthenticationPrincipal Jwt jwt, @RequestBody AuctionSearchRequest request) {
        return search.orElseThrow(() -> new AssistantUnavailableException("it is not configured"))
                .search(UUID.fromString(jwt.getSubject()), request.text()).stream().map(AuctionResponse::from).toList();
    }
}
