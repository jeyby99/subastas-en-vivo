package com.liveauctions.api.auction.domain;

import java.util.regex.Pattern;

/** A first title and description for the seller to correct (GPW-152). It only fills the form. */
public record ItemSuggestion(String title, String description) {

    private static final Pattern TAG = Pattern.compile("</?[a-zA-Z][^<>]*>");
    private static final Pattern SPACES = Pattern.compile("[\\p{Cntrl}\\p{Blank}&&[^\\n]]+");

    /**
     * What a model wrote, as plain text that publishing accepts. The screens already show it as text, so taking the
     * tags out only keeps them from the seller's eyes. Without a title there is nothing to suggest.
     */
    public static ItemSuggestion from(String title, String description) {
        String cleanTitle = cut(plain(title).replaceAll("\\s+", " "), NewAuction.MAXIMUM_TITLE);
        if (cleanTitle.length() < NewAuction.MINIMUM_TITLE) {
            throw new SuggestionUnavailableException("the answer has no title");
        }
        return new ItemSuggestion(cleanTitle, cut(plain(description), NewAuction.MAXIMUM_DESCRIPTION));
    }

    private static String plain(String text) {
        String lines = TAG.matcher(text == null ? "" : text).replaceAll("").replaceAll("\\R", "\n");
        return SPACES.matcher(lines).replaceAll(" ").strip();
    }

    private static String cut(String text, int maximum) {
        if (text.length() <= maximum) {
            return text;
        }
        boolean splitsACharacter = Character.isHighSurrogate(text.charAt(maximum - 1));
        return text.substring(0, splitsACharacter ? maximum - 1 : maximum).strip();
    }
}
