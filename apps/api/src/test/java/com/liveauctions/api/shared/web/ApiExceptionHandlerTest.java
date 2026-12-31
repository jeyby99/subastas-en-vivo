package com.liveauctions.api.shared.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.liveauctions.api.assistant.domain.DailyLimitReachedException;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * GPW-142: requests the framework rejects (no such path, wrong content type) are client errors, not
 * unexpected ones. They must not answer 500 or log at ERROR, because every ERROR log is a Sentry event:
 * anyone could use up the monthly quota with them, without signing in.
 */
@ExtendWith(OutputCaptureExtension.class)
class ApiExceptionHandlerTest {

    @RestController
    static class JsonController {
        @PostMapping(path = "/api/echo", consumes = MediaType.APPLICATION_JSON_VALUE)
        String echo(@RequestBody String body) {
            return body;
        }

        @PostMapping("/api/fail")
        String fail() {
            throw new IllegalStateException("boom");
        }
    }

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new JsonController())
            .setControllerAdvice(new ApiExceptionHandler())
            .build();

    @Test
    void answers404ForAPathWithNoHandlerWithoutLoggingAnError(CapturedOutput output) throws Exception {
        mvc.perform(get("/ws/anything"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        assertThat(output).doesNotContain("ERROR");
    }

    @Test
    void answers415ForTheWrongContentTypeWithoutLoggingAnError(CapturedOutput output) throws Exception {
        mvc.perform(post("/api/echo").contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        assertThat(output).doesNotContain("ERROR");
    }

    @Test
    void stillAnswers500AndLogsAnErrorForAnUnexpectedException(CapturedOutput output) throws Exception {
        mvc.perform(post("/api/fail"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));

        assertThat(output).contains("ERROR").contains("Unexpected error");
    }

    /** The contract allows from 1 to 86,400 seconds: never 0, which would say "try again now" (GPW-153). */
    @ParameterizedTest
    @CsvSource({"PT24H, 86400", "PT1M, 60", "PT89.5S, 90", "PT0.000000001S, 1"})
    void theLimitOfTheDaySaysHowManySecondsToWait(Duration untilTomorrow, long seconds) {
        ResponseEntity<ApiError> answer = new ApiExceptionHandler()
                .dailyLimitReached(DailyLimitReachedException.ofOneUser(untilTomorrow));

        assertThat(answer.getStatusCode().value()).isEqualTo(429);
        assertThat(answer.getHeaders().getFirst("Retry-After")).isEqualTo(String.valueOf(seconds));
        assertThat(answer.getBody().params()).isEqualTo(Map.of("retryAfterSeconds", seconds));
    }
}
