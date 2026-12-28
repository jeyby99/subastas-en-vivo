package com.liveauctions.api.shared.security;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** GPW-127: Spring decodes the path before it chooses the controller, so the log must decode it too. */
class SecurityEventLogPathTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(SecurityEventLog.class);
    private final ListAppender<ILoggingEvent> events = new ListAppender<>();

    @BeforeEach
    void collect() {
        events.start();
        logger.addAppender(events);
    }

    @AfterEach
    void stopCollecting() {
        logger.detachAppender(events);
    }

    @ParameterizedTest
    @CsvSource({"/api/auth/login, 1", "/api/auth/%6Cogin, 1", "/%61pi/auth/login, 1", "/api/auth/me, 0"})
    void logsAFailedSignInHoweverThePathIsWritten(String path, int expected) throws Exception {
        new SecurityEventLog().doFilter(new MockHttpServletRequest("POST", path), new MockHttpServletResponse(),
                (request, response) -> ((HttpServletResponse) response).setStatus(401));

        assertThat(events.list).hasSize(expected)
                .allSatisfy(event -> assertThat(event.getFormattedMessage()).contains("SIGN_IN_FAILED"));
    }
}
