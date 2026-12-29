package com.liveauctions.api.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import com.jayway.jsonpath.JsonPath;
import com.liveauctions.api.TestcontainersConfiguration;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.logback.StructuredLogEncoder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * GPW-127, OWASP A09: the requests an attacker would cause leave one JSON line each, with the event,
 * the user and a request ID. Each event is encoded as in QA and PROD (the Beanstalk bundle sets the
 * "logstash" format); the console of the tests stays as text, because Spring Boot sets it once per JVM.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class SecurityEventLogTest {

    @Autowired
    private WebApplicationContext context;

    private final Logger logger = (Logger) LoggerFactory.getLogger(SecurityEventLog.class);
    private final List<Map<String, Object>> events = new ArrayList<>();
    private final StructuredLogEncoder json = new StructuredLogEncoder();
    /** Encodes at once, like the console: the request ID leaves the MDC when the request ends. */
    private final AppenderBase<ILoggingEvent> appender = new AppenderBase<>() {
        @Override
        protected void append(ILoggingEvent event) {
            events.add(JsonPath.parse(new String(json.encode(event), StandardCharsets.UTF_8)).read("$"));
        }
    };

    private MockMvc mvc;

    @BeforeEach
    void collectTheEventsAsJson() {
        json.setContext(logger.getLoggerContext());
        json.setFormat("logstash");
        json.start();
        appender.start();
        logger.addAppender(appender);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @AfterEach
    void stopCollecting() {
        logger.detachAppender(appender);
    }

    /** Every test uses its own client IP, because the per-client sign-in limit is shared by the context. */
    private static MockHttpServletRequestBuilder signIn(String email, String clientIp) {
        return post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
                        {"email": "%s", "password": "Wrong-Password-1"}
                        """.formatted(email))
                .with(request -> {
                    request.setRemoteAddr(clientIp);
                    return request;
                });
    }

    @Test
    void logsAFailedSignInWithTheRequestIdOfTheAnswerAndWithoutTheEmail(CapturedOutput output) throws Exception {
        MvcResult result = mvc.perform(signIn("ghost@test.local", "198.51.100.1"))
                .andExpect(status().isUnauthorized()).andReturn();

        String requestId = result.getResponse().getHeader("X-Request-Id");
        assertThat(UUID.fromString(requestId)).isNotNull();
        assertThat(events).singleElement().satisfies(event -> assertThat(event)
                .containsEntry("event", "SIGN_IN_FAILED")
                .containsEntry("level", "WARN")
                .containsEntry("status", 401)
                .containsEntry("method", "POST")
                .containsEntry("path", "/api/auth/login")
                .containsEntry("requestId", requestId)
                .doesNotContainKey("userId"));
        assertThat(events.toString() + output).doesNotContain("ghost@test.local").doesNotContain("Wrong-Password-1");
    }

    @Test
    void logsARateLimitHitWhenTheEmailIsBlocked() throws Exception {
        for (int i = 0; i < 5; i++) {
            mvc.perform(signIn("blocked@test.local", "198.51.100.2")).andExpect(status().isUnauthorized());
        }
        mvc.perform(signIn("blocked@test.local", "198.51.100.2")).andExpect(status().isTooManyRequests());

        assertThat(events).extracting(event -> event.get("event"))
                .containsExactly("SIGN_IN_FAILED", "SIGN_IN_FAILED", "SIGN_IN_FAILED", "SIGN_IN_FAILED",
                        "SIGN_IN_FAILED", "RATE_LIMITED");
    }

    @Test
    void logsTheGroupOfARequestLimitHitWithoutTheIp() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auctions");
        request.setRemoteAddr("203.0.113.7");
        new SecurityEventLog().doFilter(request, new MockHttpServletResponse(), (req, res) -> {
            req.setAttribute("rateLimitGroup", "writes");
            ((MockHttpServletResponse) res).setStatus(429);
        });

        assertThat(events).singleElement().satisfies(event -> assertThat(event)
                .containsEntry("event", "RATE_LIMITED")
                .containsEntry("status", 429)
                .containsEntry("limit", "writes"));
        assertThat(events.toString()).doesNotContain("203.0.113.7");
    }

    @Test
    void logsADeniedRequestWithTheUserId() throws Exception {
        String userId = UUID.randomUUID().toString();

        mvc.perform(post("/api/auctions").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .with(jwt().jwt(token -> token.subject(userId))
                                .authorities(new SimpleGrantedAuthority("ROLE_BUYER"))))
                .andExpect(status().isForbidden());

        assertThat(events).singleElement().satisfies(event -> assertThat(event)
                .containsEntry("event", "ACCESS_DENIED")
                .containsEntry("status", 403)
                .containsEntry("userId", userId));
    }

    @Test
    void logsNothingForANormalRequestOrAMissingToken() throws Exception {
        mvc.perform(get("/api/auctions")).andExpect(status().isOk());
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());

        assertThat(events).isEmpty();
    }

    @Test
    void ignoresARequestIdSentByTheClient() throws Exception {
        MvcResult result = mvc.perform(signIn("ghost@test.local", "198.51.100.3").header("X-Request-Id", "forged"))
                .andExpect(status().isUnauthorized()).andReturn();

        assertThat(result.getResponse().getHeader("X-Request-Id")).isNotBlank().isNotEqualTo("forged");
        assertThat(events.toString()).doesNotContain("forged");
    }
}
