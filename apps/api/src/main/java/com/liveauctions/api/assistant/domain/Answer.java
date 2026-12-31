package com.liveauctions.api.assistant.domain;

import java.util.List;

/** What the assistant says, and the rules it comes from. Without a source there is no answer. */
public record Answer(boolean answered, String text, List<Passage> sources) {

    private static final String NOT_FOUND = "No encuentro la respuesta en las reglas de las subastas.";

    public static Answer from(String text, List<Passage> sources) {
        return sources.isEmpty() || text == null || text.isBlank() ? notFound() : new Answer(true, text.strip(), sources);
    }

    public static Answer notFound() {
        return new Answer(false, NOT_FOUND, List.of());
    }
}
