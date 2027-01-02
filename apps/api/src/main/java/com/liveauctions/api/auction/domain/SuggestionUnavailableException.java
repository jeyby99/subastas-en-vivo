package com.liveauctions.api.auction.domain;

/**
 * No text can be suggested now: the provider is off, did not answer, or its answer cannot be used (GPW-152). The
 * reason goes to the log, so it never has the photo, the text or the key. Publishing does not depend on it.
 */
public class SuggestionUnavailableException extends RuntimeException {

    public SuggestionUnavailableException(String reason) {
        super(reason);
    }
}
