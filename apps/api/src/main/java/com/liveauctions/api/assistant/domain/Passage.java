package com.liveauctions.api.assistant.domain;

/** A text that can be found by its meaning: an auction or a rule. */
public record Passage(String id, String title, String text) {
}
