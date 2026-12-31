package com.liveauctions.api.assistant.application.port.out;

import com.liveauctions.api.assistant.domain.Passage;
import java.util.List;

/** Writes an answer with the passages that it receives, and nothing else. */
public interface LanguageModel {

    /** What the model wrote and the ids it says it used. Nobody has checked them yet. */
    record Draft(boolean answered, String text, List<String> sources) {
    }

    /** Throws AssistantUnavailableException when the provider does not answer. */
    Draft answer(String question, List<Passage> passages);
}
