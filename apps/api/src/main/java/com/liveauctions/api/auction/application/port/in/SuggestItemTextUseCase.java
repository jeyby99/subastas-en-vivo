package com.liveauctions.api.auction.application.port.in;

import com.liveauctions.api.auction.domain.ItemPhoto;
import com.liveauctions.api.auction.domain.ItemSuggestion;
import java.util.UUID;

/** A first title and description of an item, from its photo (GPW-152). Nothing is saved or published. */
public interface SuggestItemTextUseCase {

    /** @param sellerId only for the limit of the day: the provider never gets it */
    ItemSuggestion suggest(UUID sellerId, ItemPhoto photo);
}
