package com.liveauctions.api.auction.application;

import com.liveauctions.api.assistant.application.DailyLimit;
import com.liveauctions.api.auction.application.port.in.SuggestItemTextUseCase;
import com.liveauctions.api.auction.application.port.out.PhotoDescriber;
import com.liveauctions.api.auction.domain.ItemPhoto;
import com.liveauctions.api.auction.domain.ItemSuggestion;
import com.liveauctions.api.auction.domain.SuggestionUnavailableException;
import java.util.Optional;
import java.util.UUID;

/**
 * Asks a vision model for the first text of an item (GPW-152). The model only proposes: this class decides who can
 * still ask today, and {@link ItemSuggestion} what reaches the form.
 */
public class SuggestItemTextService implements SuggestItemTextUseCase {

    private final Optional<PhotoDescriber> describer;
    private final DailyLimit limit;

    /**
     * @param describer empty without the settings of the provider
     * @param limit the same one as the assistant: one count for everything that uses the provider (GPW-153)
     */
    public SuggestItemTextService(Optional<PhotoDescriber> describer, DailyLimit limit) {
        this.describer = describer;
        this.limit = limit;
    }

    @Override
    public ItemSuggestion suggest(UUID sellerId, ItemPhoto photo) {
        PhotoDescriber provider = describer
                .orElseThrow(() -> new SuggestionUnavailableException("it is not configured"));
        limit.use(sellerId);
        PhotoDescriber.Draft draft = provider.describe(photo);
        return ItemSuggestion.from(draft.title(), draft.description());
    }
}
