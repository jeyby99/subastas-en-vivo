package com.liveauctions.api.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.liveauctions.api.TestcontainersConfiguration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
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
 * DEBUG here, louder than in any environment, so the check also covers what they print.
 */
@SpringBootTest(properties = {
        "logging.level.org.springframework.web=DEBUG",
        "logging.level.org.springframework.security=DEBUG"
})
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

    @Autowired
    private WebApplicationContext context;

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
