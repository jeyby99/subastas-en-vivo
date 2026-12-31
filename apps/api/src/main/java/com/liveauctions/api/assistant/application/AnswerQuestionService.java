package com.liveauctions.api.assistant.application;

import com.liveauctions.api.assistant.application.port.in.AskAssistantUseCase;
import com.liveauctions.api.assistant.application.port.in.PrepareRulesUseCase;
import com.liveauctions.api.assistant.application.port.out.Embeddings;
import com.liveauctions.api.assistant.application.port.out.LanguageModel;
import com.liveauctions.api.assistant.application.port.out.LanguageModel.Draft;
import com.liveauctions.api.assistant.application.port.out.Rules;
import com.liveauctions.api.assistant.application.port.out.VectorStore.Match;
import com.liveauctions.api.assistant.domain.Answer;
import com.liveauctions.api.assistant.domain.AssistantUnavailableException;
import com.liveauctions.api.assistant.domain.InvalidTextException;
import com.liveauctions.api.assistant.domain.Passage;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Retrieval-augmented generation over the rules (GPW-153): it finds the closest rules, the language model writes
 * the answer only with them, and this class, not the model, decides which sources are real.
 */
public class AnswerQuestionService implements AskAssistantUseCase, PrepareRulesUseCase {

    static final int PASSAGES = 4;
    static final int MAXIMUM_LENGTH = 300;

    private final Map<String, Passage> rules = new LinkedHashMap<>();
    private final PassageIndex index;
    private final Embeddings embeddings;
    private final LanguageModel model;
    private final DailyLimit limit;
    private final double maximumDistance;

    /** @param maximumDistance a rule farther than this has nothing to do with the question */
    public AnswerQuestionService(Rules rules, PassageIndex index, Embeddings embeddings, LanguageModel model,
                                 DailyLimit limit, double maximumDistance) {
        rules.all().forEach(rule -> this.rules.put(rule.id(), rule));
        this.index = index;
        this.embeddings = embeddings;
        this.model = model;
        this.limit = limit;
        this.maximumDistance = maximumDistance;
    }

    @Override
    public void prepareRules() {
        index.replaceWith(rules.values());
    }

    @Override
    public Answer ask(UUID userId, String question) {
        String text = InvalidTextException.require("question", question, MAXIMUM_LENGTH);
        limit.use(userId);
        List<Match> closest = index.closest(rules.keySet(), embeddings.ofQuestion(text), PASSAGES);
        if (closest.isEmpty()) {
            throw new AssistantUnavailableException("the rules are not ready yet");
        }
        List<Passage> found = closest.stream().filter(match -> match.distance() <= maximumDistance)
                .map(match -> rules.get(match.id())).toList();
        if (found.isEmpty()) {
            return Answer.notFound(); // without asking the language model
        }
        Draft draft = model.answer(text, found);
        return draft.answered()
                ? Answer.from(draft.text(), found.stream().filter(rule -> draft.sources().contains(rule.id())).toList())
                : Answer.notFound();
    }
}
