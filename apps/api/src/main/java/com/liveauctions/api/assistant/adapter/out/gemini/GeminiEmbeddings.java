package com.liveauctions.api.assistant.adapter.out.gemini;

import com.liveauctions.api.assistant.application.port.out.Embeddings;
import com.liveauctions.api.assistant.domain.AssistantUnavailableException;
import com.liveauctions.api.assistant.domain.Passage;
import com.liveauctions.api.shared.assistant.ConditionalOnAssistant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Embeddings of gemini-embedding-2. That model has no {@code taskType}: the task is written before the text, in the
 * format of its guide (https://ai.google.dev/gemini-api/docs/embeddings, read on 2026-12-30).
 */
@Component
@ConditionalOnAssistant
class GeminiEmbeddings implements Embeddings {

    /** The same as the column of db/vectors. The model already normalizes this size. */
    static final int DIMENSIONS = 768;

    private final GeminiApi gemini;
    private final String model;

    GeminiEmbeddings(GeminiApi gemini, @Value("${app.ai.embedding-model}") String model) {
        this.gemini = gemini;
        this.model = model;
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public List<float[]> ofPassages(List<Passage> passages) {
        return embed(passages.stream()
                .map(passage -> "title: " + passage.title() + " | text: " + passage.text()).toList());
    }

    @Override
    public float[] ofSearch(String text) {
        return embed(List.of("task: search result | query: " + text)).get(0);
    }

    @Override
    public float[] ofQuestion(String text) {
        return embed(List.of("task: question answering | query: " + text)).get(0);
    }

    /** One request for each text: several texts in the same request give a single embedding for all of them. */
    private List<float[]> embed(List<String> texts) {
        List<Map<String, Object>> requests = texts.stream().map(text -> Map.<String, Object>of(
                "model", "models/" + model,
                "content", Map.of("parts", List.of(Map.of("text", text))),
                "outputDimensionality", DIMENSIONS)).toList();
        JsonNode answer = gemini.call(model, "batchEmbedContents", Map.of("requests", requests));
        List<float[]> embeddings = new ArrayList<>();
        for (JsonNode embedding : answer.path("embeddings")) {
            embeddings.add(numbers(embedding.path("values")));
        }
        if (embeddings.size() != texts.size()) {
            throw new AssistantUnavailableException(
                    "Gemini sent " + embeddings.size() + " embeddings for " + texts.size() + " texts");
        }
        return embeddings;
    }

    private static float[] numbers(JsonNode values) {
        if (values.size() != DIMENSIONS) {
            throw new AssistantUnavailableException("Gemini sent an embedding of " + values.size() + " numbers");
        }
        float[] numbers = new float[DIMENSIONS];
        for (int i = 0; i < DIMENSIONS; i++) {
            numbers[i] = values.get(i).floatValue();
        }
        return numbers;
    }
}
