package com.liveauctions.api.auction.adapter.in.web;

import com.liveauctions.api.assistant.domain.DailyLimitReachedException;
import com.liveauctions.api.auction.application.port.in.SuggestItemTextUseCase;
import com.liveauctions.api.auction.domain.InvalidAuctionException;
import com.liveauctions.api.auction.domain.ItemPhoto;
import com.liveauctions.api.auction.domain.ItemSuggestion;
import com.liveauctions.api.auction.domain.SuggestionUnavailableException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** A first title and description of an item, from its photo (GPW-152). Only sellers get here (SecurityConfiguration). */
@RestController
class ItemSuggestionController {

    private static final Logger log = LoggerFactory.getLogger(ItemSuggestionController.class);

    record ItemSuggestionResponse(String title, String description) {
    }

    private final SuggestItemTextUseCase suggestions;

    ItemSuggestionController(SuggestItemTextUseCase suggestions) {
        this.suggestions = suggestions;
    }

    /** The body is a stream, so a file that is too large is never read whole. */
    @PostMapping("/api/auctions/suggestion")
    @Operation(requestBody = @RequestBody(required = true, content = @Content(mediaType = "image/jpeg",
            schema = @Schema(type = "string", format = "binary"))))
    ItemSuggestionResponse suggest(@AuthenticationPrincipal Jwt jwt, InputStream body) {
        long start = System.nanoTime();
        String result = "failed";
        try {
            ItemSuggestion suggestion = suggestions.suggest(UUID.fromString(jwt.getSubject()), photoOf(body));
            result = "done";
            return new ItemSuggestionResponse(suggestion.title(), suggestion.description());
        } catch (InvalidAuctionException e) {
            result = "not a valid photo";
            throw e;
        } catch (DailyLimitReachedException e) {
            result = "over the limit of the day";
            throw e;
        } catch (SuggestionUnavailableException e) {
            result = "unavailable (" + e.getMessage() + ")";
            throw e;
        } finally {
            // Never the photo or the texts (criterion 8).
            log.info("Item suggestion: {}, in {} ms", result, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
        }
    }

    private static ItemPhoto photoOf(InputStream body) {
        try {
            return new ItemPhoto(body.readNBytes(ItemPhoto.MAXIMUM_BYTES + 1));
        } catch (IOException e) {
            throw new InvalidAuctionException("photo", "The photo did not arrive complete.");
        }
    }
}
