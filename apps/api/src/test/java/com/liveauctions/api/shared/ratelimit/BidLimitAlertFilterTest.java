package com.liveauctions.api.shared.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.jayway.jsonpath.JsonPath;
import com.liveauctions.api.shared.valkey.SharedCounters;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.logging.logback.StructuredLogEncoder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * GPW-91, criterion 1: the line, encoded as in QA and PROD, with the real order of the filters and no
 * database. The host may send 2 writes a minute and the user 10 bids, so the limit of the host rejects first.
 */
@SpringBootTest(classes = BidLimitAlertFilterTest.FiltersOnly.class, properties = {
        "app.rate-limit.enabled=true",
        "app.rate-limit.writes-per-host=2",
        "management.endpoint.health.group.lb.include=ping"})
@AutoConfigureMockMvc
class BidLimitAlertFilterTest {

    private static final String BIDS = "/api/auctions/a1/bids";
    private static Instant now = Instant.parse("2026-12-29T15:00:05Z");

    private final Logger logger = (Logger) LoggerFactory.getLogger(BidLimitAlertFilter.class);
    private final ListAppender<ILoggingEvent> lines = new ListAppender<>();

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void listen() {
        now = now.plus(Duration.ofHours(1)); // no counter of another test is left
        lines.start();
        logger.addAppender(lines);
    }

    @AfterEach
    void stopListening() {
        logger.detachAppender(lines);
    }

    /** Three writes in each of three minutes: the third one of each minute gets 429. */
    private void passTheLimitInThreeMinutes(MockHttpServletRequestBuilder write) throws Exception {
        for (int minute = 0; minute < 3; minute++) {
            assertThat(lines.list).isEmpty();
            for (int i = 0; i < 3; i++) {
                int status = mvc.perform(write).andReturn().getResponse().getStatus();
                assertThat(status == 429).isEqualTo(i == 2);
            }
            now = now.plus(Duration.ofMinutes(1));
        }
    }

    @Test
    void writesOneLineWithTheUserWhateverLimitRejectedTheBid() throws Exception {
        passTheLimitInThreeMinutes(post(BIDS)
                .with(jwt().jwt(token -> token.subject("user-7").claim("email", "sara@test.local"))));

        assertThat(lines.list).hasSize(1);
        String json = encode(lines.list.get(0));
        assertThat(JsonPath.parse(json).<Map<String, Object>>read("$"))
                .containsEntry("event", "BID_LIMIT_REPEATED")
                .containsEntry("message", "Security event BID_LIMIT_REPEATED")
                .containsEntry("level", "WARN")
                .containsEntry("userId", "user-7");
        assertThat(json).doesNotContain("sara@test.local").doesNotContain("127.0.0.1");
    }

    @Test
    void ignoresAVisitorWithoutASession() throws Exception {
        passTheLimitInThreeMinutes(post(BIDS));

        assertThat(lines.list).isEmpty();
    }

    @Test
    void ignoresTheOtherWrites() throws Exception {
        passTheLimitInThreeMinutes(post("/api/auctions").with(jwt()));

        assertThat(lines.list).isEmpty();
    }

    private String encode(ILoggingEvent event) {
        StructuredLogEncoder encoder = new StructuredLogEncoder();
        encoder.setContext(logger.getLoggerContext());
        encoder.setFormat("logstash");
        encoder.start();
        return new String(encoder.encode(event), StandardCharsets.UTF_8);
    }

    @Configuration
    @EnableAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
    @ComponentScan
    @Import(SharedCounters.class)
    static class FiltersOnly {

        @Bean
        Clock clock() {
            return new Clock() {
                @Override
                public Instant instant() {
                    return now;
                }

                @Override
                public ZoneId getZone() {
                    return ZoneOffset.UTC;
                }

                @Override
                public Clock withZone(ZoneId zone) {
                    return this;
                }
            };
        }

        @Bean
        SecurityFilterChain everybodyEnters(HttpSecurity http) throws Exception {
            return http.csrf(csrf -> csrf.disable()).authorizeHttpRequests(auth -> auth.anyRequest().permitAll()).build();
        }
    }
}
