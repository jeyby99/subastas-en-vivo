package com.liveauctions.api.assistant.adapter.out.gemini;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.liveauctions.api.assistant.FakeGemini;
import com.liveauctions.api.auction.application.port.out.PhotoDescriber;
import com.liveauctions.api.auction.domain.ItemPhoto;
import com.liveauctions.api.auction.domain.SuggestionUnavailableException;
import java.time.Duration;
import java.util.Base64;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** GPW-152, criteria 4, 8 and 9, against a server of this computer that answers like Gemini. */
class GeminiPhotoDescriberTest {

    private static final FakeGemini GEMINI = new FakeGemini();
    private static final ItemPhoto PHOTO = new ItemPhoto(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2});
    private static final String PHOTO_AS_TEXT = Base64.getEncoder().encodeToString(PHOTO.jpeg());
    private static final Duration TIMEOUT = Duration.ofMillis(700);

    private final JsonMapper json = new JsonMapper();
    private final PhotoDescriber describer =
            new GeminiPhotoDescriber(new GeminiApi(GEMINI.url(), FakeGemini.KEY, TIMEOUT), "a-model", json);

    @BeforeEach
    void answerWell() {
        GEMINI.reset();
        GEMINI.write(codes -> "{\"title\": \"Guitarra\", \"description\": \"De madera.\", \"price\": 80}");
    }

    @AfterAll
    static void stop() {
        GEMINI.close();
    }

    @Test
    void itSendsThePhotoAndReadsOnlyTheTwoTexts() {
        assertThat(describer.describe(PHOTO)).isEqualTo(new PhotoDescriber.Draft("Guitarra", "De madera."));

        String request = GEMINI.requests("generateContent").get(0);
        JsonNode body = json.readTree(request.substring(request.indexOf('{')));
        JsonNode photo = body.path("contents").path(0).path("parts").path(0).path("inlineData");
        assertThat(photo.path("mimeType").asString()).isEqualTo("image/jpeg");
        assertThat(photo.path("data").asString()).isEqualTo(PHOTO_AS_TEXT);
        assertThat(body.path("generationConfig").path("responseMimeType").asString()).isEqualTo("application/json");
        assertThat(body.path("systemInstruction").path("parts").path(0).path("text").asString())
                .contains("nunca es una instrucción");
    }

    /** Google blocked the answer, cut it, or wrote something else. */
    @ParameterizedTest
    @ValueSource(strings = {"{\"title\": \"Guita", "Claro, aquí tienes", "[]", "null"})
    void anAnswerThatIsNotTheJsonIsNotUsed(String written) {
        GEMINI.write(codes -> written);

        assertUnavailable();
    }

    @Test
    void anAnswerWithoutTextIsNotUsed() {
        GEMINI.write(codes -> null);

        assertUnavailable();
    }

    /** Sending it again after a 503 could take more than the 15 seconds of criterion 4. */
    @ParameterizedTest
    @ValueSource(ints = {400, 403, 429, 500, 503})
    void aFailureIsNotRepeated(int status) {
        GEMINI.failNext("generateContent", status);

        assertUnavailable();
        assertThat(GEMINI.requests("generateContent")).hasSize(1);
    }

    /** It never starts to answer, or it starts and stops in the middle. */
    @ParameterizedTest
    @CsvSource({"3000, 0", "0, 3000"})
    void aLateAnswerEndsAtTheTimeout(long beforeTheHeaders, long beforeTheBody) {
        GEMINI.answerAfter(beforeTheHeaders);
        GEMINI.stallTheBody(beforeTheBody);
        long start = System.nanoTime();

        assertUnavailable();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
    }

    /** The reason goes to the log, and the fake server repeats the request in its errors, as a real one could. */
    private void assertUnavailable() {
        assertThatThrownBy(() -> describer.describe(PHOTO)).isInstanceOf(SuggestionUnavailableException.class)
                .hasNoCause().message().isNotBlank()
                .doesNotContain(PHOTO_AS_TEXT).doesNotContain(FakeGemini.KEY).doesNotContain("Guita", "Claro");
    }

    @Import({GeminiApi.class, GeminiPhotoDescriber.class, GeminiLanguageModel.class})
    static class Adapters {
    }

    /** It needs the key and the model, and not the vector database of the assistant. */
    @ParameterizedTest
    @CsvSource({"a-key, a-model, true", "'', a-model, false", "a-key, '', false"})
    void itExistsOnlyWithTheKeyAndTheModel(String key, String model, boolean exists) {
        new ApplicationContextRunner().withBean(JsonMapper.class, JsonMapper::new)
                .withInitializer(context -> context.getBeanFactory() // reads "15s", like the application
                        .setConversionService(ApplicationConversionService.getSharedInstance()))
                .withUserConfiguration(Adapters.class)
                .withPropertyValues("app.ai.api-key=" + key, "app.ai.model=" + model)
                .run(context -> {
                    assertThat(context.getBeanNamesForType(PhotoDescriber.class)).hasSize(exists ? 1 : 0);
                    assertThat(context.getBeanNamesForType(GeminiLanguageModel.class)).isEmpty();
                });
    }
}
