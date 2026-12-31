package com.liveauctions.api.assistant.domain;

/** The text of a search or a question cannot be used; {@link #field()} names it. */
public class InvalidTextException extends RuntimeException {

    private final String field;

    private InvalidTextException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String field() {
        return field;
    }

    /** The text without spaces around it, when it has between 1 and {@code maximum} characters. */
    public static String require(String field, String text, int maximum) {
        String clean = text == null ? "" : text.strip();
        if (clean.isEmpty() || clean.length() > maximum) {
            throw new InvalidTextException(field, "Write between 1 and " + maximum + " characters.");
        }
        return clean;
    }
}
