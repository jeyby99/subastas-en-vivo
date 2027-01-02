package com.liveauctions.api.assistant.adapter.out.gemini;

import com.liveauctions.api.assistant.domain.AssistantUnavailableException;
import com.liveauctions.api.shared.assistant.ConditionalOnLanguageModel;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

/** One call to the Gemini API of Google. The key goes in a header, so it is never in an address or a log. */
@Component
@ConditionalOnLanguageModel
class GeminiApi {

    private static final Duration TO_CONNECT = Duration.ofSeconds(2);
    private static final Duration BEFORE_THE_SECOND_CALL = Duration.ofSeconds(1);

    private final RestClient http;

    GeminiApi(@Value("${app.ai.base-url:https://generativelanguage.googleapis.com/v1beta}") String url,
              @Value("${app.ai.api-key}") String key,
              @Value("${app.ai.timeout:15s}") Duration toAnswer) {
        JdkClientHttpRequestFactory requests =
                new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(TO_CONNECT).build());
        requests.setReadTimeout(toAnswer);
        http = RestClient.builder().baseUrl(url).requestFactory(requests).defaultHeader("x-goog-api-key", key).build();
    }

    /** @param operation for example {@code generateContent} */
    JsonNode call(String model, String operation, Object body) {
        return answerOf(operation, () -> send(model, operation, body));
    }

    /** Like {@link #call}, without the second try, so the timeout is the most that a person waits (GPW-152). */
    JsonNode callOnce(String model, String operation, Object body) {
        return answerOf(operation, () -> sendOnce(model, operation, body));
    }

    /** What the model wrote in an answer of {@code generateContent}. Empty when Google stopped it. */
    static String textOf(JsonNode answer) {
        StringBuilder written = new StringBuilder();
        for (JsonNode part : answer.path("candidates").path(0).path("content").path("parts")) {
            if (!part.path("thought").asBoolean(false)) {
                written.append(part.path("text").asString(""));
            }
        }
        return written.toString();
    }

    private static JsonNode answerOf(String operation, Supplier<JsonNode> request) {
        try {
            JsonNode answer = request.get();
            if (answer == null) {
                throw new AssistantUnavailableException("Gemini answered nothing to " + operation);
            }
            return answer;
        } catch (RestClientResponseException e) {
            // Only the status: the body can repeat the text of the person.
            throw new AssistantUnavailableException("Gemini answered " + e.getStatusCode().value() + " to " + operation);
        } catch (RestClientException e) {
            throw new AssistantUnavailableException("Gemini did not answer to " + operation, e);
        }
    }

    /**
     * Google answers 503 when a model is full, often only for a moment, so that one is sent again, once. The other
     * failures are not: a second call would use more of the limit of the key, or make the person wait twice.
     */
    private JsonNode send(String model, String operation, Object body) {
        try {
            return sendOnce(model, operation, body);
        } catch (HttpServerErrorException.ServiceUnavailable full) {
            try {
                Thread.sleep(BEFORE_THE_SECOND_CALL.toMillis());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw full;
            }
            return sendOnce(model, operation, body);
        }
    }

    private JsonNode sendOnce(String model, String operation, Object body) {
        return http.post().uri("/models/{model}:" + operation, model)
                .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(JsonNode.class);
    }
}
