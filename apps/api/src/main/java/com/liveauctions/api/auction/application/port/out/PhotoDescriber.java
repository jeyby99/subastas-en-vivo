package com.liveauctions.api.auction.application.port.out;

import com.liveauctions.api.auction.domain.ItemPhoto;

/** The vision model that looks at the photo of an item (GPW-152). Its answer is not trusted. */
public interface PhotoDescriber {

    /** What the model wrote, as it came. */
    record Draft(String title, String description) {
    }

    /** Throws SuggestionUnavailableException when the provider does not give a draft. */
    Draft describe(ItemPhoto photo);
}
