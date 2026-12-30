package com.liveauctions.api.assistant.adapter.out.gemini;

import com.liveauctions.api.assistant.domain.AssistantUnavailableException;
import com.liveauctions.api.shared.assistant.ConditionalOnAssistant;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

/** One call to the Gemini API of Google. The key goes in a header, so it is never in an address or a log. */
@Component
@ConditionalOnAssistant
class GeminiApi {

    private static final Duration TO_CONNECT = Duration.ofSeconds(2);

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
        try {
            JsonNode answer = http.post().uri("/models/{model}:" + operation, model)
                    .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(JsonNode.class);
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
}
