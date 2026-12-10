package com.liveauctions.api.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.liveauctions.api.TestcontainersConfiguration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;

/**
 * GPW-120, OWASP A09: no password, JWT or Authorization header in the logs, across a sign-up, a
 * sign-in, a signed-in request and one that fails with 500. Spring's web and security logs run at
 * DEBUG during the test, louder than in any environment, so the check also covers what they print.
 * The levels go back afterwards, so other tests in the same run keep their normal output.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, SecretsStayOutOfLogsTest.FailingEndpoint.class})
@ExtendWith(OutputCaptureExtension.class)
class SecretsStayOutOfLogsTest {

    private static final String PASSWORD = "Never-Log-Me-" + UUID.randomUUID();

    /** A signed-in endpoint that fails, to go through the error log of ApiExceptionHandler. */
    @TestConfiguration
    @RestController
    static class FailingEndpoint {
        @PostMapping("/api/test/fail")
        String fail() {
            throw new IllegalStateException("boom");
        }
    }

    private static final List<String> LOUD_LOGGERS = List.of(
            "org.springframework.web", "org.springframework.security");

    @Autowired
    private WebApplicationContext context;

    private final LoggingSystem logging = LoggingSystem.get(getClass().getClassLoader());

    @BeforeEach
    void logAtDebug() {
        LOUD_LOGGERS.forEach(logger -> logging.setLogLevel(logger, LogLevel.DEBUG));
    }

    @AfterEach
    void restoreTheLogLevels() {
        LOUD_LOGGERS.forEach(logger -> logging.setLogLevel(logger, null));
    }

    @Test
    void keepsPasswordsTokensAndTheAuthorizationHeaderOutOfTheLogs(CapturedOutput output) throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String email = "logs-" + UUID.randomUUID() + "@test.local";

        String registered = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                        {"displayName": "Ana", "email": "%s", "password": "%s", "city": "Quito"}
                        """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(registered, "$.token");

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
                        {"email": "%s", "password": "%s"}
                        """.formatted(email, PASSWORD)))
                .andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mvc.perform(post("/api/test/fail").header("Authorization", "Bearer " + token))
                .andExpect(status().isInternalServerError());

        assertThat(output).contains("Unexpected error"); // the error log did run
        assertThat(output.getAll())
                .doesNotContain(PASSWORD)
                .doesNotContain(token)
                .doesNotContain("Bearer ey")
                .doesNotContainIgnoringCase("authorization:");
    }
}
