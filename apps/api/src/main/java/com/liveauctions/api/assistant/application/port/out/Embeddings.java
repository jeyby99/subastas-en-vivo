package com.liveauctions.api.assistant.application.port.out;

import com.liveauctions.api.assistant.domain.Passage;
import java.util.List;

/**
 * Turns a text into the list of numbers that represents its meaning. Every method throws
 * AssistantUnavailableException when the provider does not answer.
 */
public interface Embeddings {

    /** The numbers of two models cannot be compared, so the index is built again when the name changes. */
    String model();

    /** One for each passage, in the same order. */
    List<float[]> ofPassages(List<Passage> passages);

    float[] ofSearch(String text);

    float[] ofQuestion(String text);
}
