package com.liveauctions.api.shared.monitoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.jayway.jsonpath.JsonPath;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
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
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.config.FixedRateTask;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.socket.config.WebSocketMessageBrokerStats;

/** GPW-91, criteria 2 and 5: the lines, encoded as in QA and PROD, with a real server and no database. */
@SpringBootTest(classes = ApiHealthTaskTest.ServerOnly.class, webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = "management.endpoint.health.group.lb.include=ping")
class ApiHealthTaskTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(ApiHealthTask.class);
    private final ListAppender<ILoggingEvent> lines = new ListAppender<>();
    private final HttpClient client = HttpClient.newHttpClient();
    private Instant now = Instant.parse("2026-12-27T15:00:00Z");
    private ApiHealthTask task;

    @LocalServerPort
    private int port;

    @Autowired
    private MeterRegistry registry;

    @Autowired
    private WebSocketMessageBrokerStats live;

    @Autowired
    private ScheduledAnnotationBeanPostProcessor scheduler;

    @BeforeEach
    void startFromZero() {
        registry.clear();
        task = new ApiHealthTask(registry, live, () -> now);
        lines.start();
        logger.addAppender(lines);
    }

    @AfterEach
    void stopListening() {
        logger.detachAppender(lines);
    }

    /** The server counts a request just after it answers, so each one waits until the meter has its status. */
    private void call(String path, int status) throws Exception {
        long before = counted(status);
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build();
        assertThat(client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(status);
        await().atMost(Duration.ofSeconds(5)).until(() -> counted(status) == before + 1);
    }

    private long counted(int status) {
        return registry.find("http.server.requests").tag("status", String.valueOf(status)).timers().stream()
                .mapToLong(Timer::count).sum();
    }

    private Map<String, Object> onlyLineAfter(Duration time) {
        now = now.plus(time);
        task.checkTheLastMinutes();
        assertThat(lines.list).hasSize(1);
        StructuredLogEncoder encoder = new StructuredLogEncoder();
        encoder.setContext(logger.getLoggerContext());
        encoder.setFormat("logstash");
        encoder.start();
        return JsonPath.parse(new String(encoder.encode(lines.list.get(0)), StandardCharsets.UTF_8)).read("$");
    }

    @Test
    void theMeterHasTheStatusOfEachAnswer() throws Exception {
        call("/api/answers/200", 200);
        call("/api/answers/404", 404);
        call("/api/answers/503", 503);
        call("/api/broken", 500);
    }

    @Test
    void writesTheErrorRateWithBothNumbers() throws Exception {
        for (int i = 0; i < 17; i++) {
            call("/api/answers/200", 200);
        }
        call("/api/answers/404", 404);
        call("/api/answers/503", 503);
        call("/api/broken", 500);

        assertThat(onlyLineAfter(Duration.ofMinutes(1)))
                .containsEntry("event", "ERROR_RATE_HIGH")
                .containsEntry("level", "WARN")
                .containsEntry("requests", 20)
                .containsEntry("serverErrors", 2);
    }

    /** GPW-158: SOAP answers 500 also when the request of the client is wrong. */
    @Test
    void theFaultsOfSoapDoNotCount() throws Exception {
        call("/api/answers/200", 200);
        registry.timer("http.server.requests", "uri", SoapRoute.PATH, "status", "500").record(Duration.ofMillis(5));

        assertThat(onlyLineAfter(Duration.ofMinutes(5)))
                .containsEntry("event", "API_STATS")
                .containsEntry("requests", 1)
                .containsEntry("serverErrors", 0);
    }

    /** GPW-156: GraphQL answers 200 also when a query fails inside. */
    @Test
    void aFailureWithStatus200IsAlsoAServerError() throws Exception {
        for (int i = 0; i < 20; i++) {
            call("/api/answers/200", 200);
        }
        new HiddenFailures(registry).count();
        new HiddenFailures(registry).count();

        assertThat(onlyLineAfter(Duration.ofMinutes(1)))
                .containsEntry("event", "ERROR_RATE_HIGH")
                .containsEntry("requests", 20)
                .containsEntry("serverErrors", 2);
    }

    /** Security rejects before the route is known: it counts. The check of the load balancer does not. */
    @Test
    void writesTheStatisticsWithTheOpenLiveConnections() throws Exception {
        call("/api/answers/200", 200);
        call("/api/private", 403);
        call("/actuator/health/lb", 200);
        WebSocket tab = client.newWebSocketBuilder().subprotocols("v12.stomp")
                .buildAsync(URI.create("ws://localhost:" + port + "/ws"), new WebSocket.Listener() { }).join();
        await().atMost(Duration.ofSeconds(5)).until(() -> live.getWebSocketSessionStats().getWebSocketSessions() == 1);

        assertThat(onlyLineAfter(Duration.ofMinutes(5)))
                .containsEntry("event", "API_STATS")
                .containsEntry("level", "INFO")
                .containsEntry("requests", 2)
                .containsEntry("serverErrors", 0)
                .containsEntry("liveConnections", 1)
                .containsKey("averageMs");
        tab.abort();
    }

    @Test
    void runsEveryMinute() {
        assertThat(scheduler.getScheduledTasks()).singleElement()
                .satisfies(run -> assertThat(((FixedRateTask) run.getTask()).getIntervalDuration())
                        .isEqualTo(Duration.ofMinutes(1)));
    }

    @Configuration
    @EnableAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
    @ComponentScan("com.liveauctions.api.shared.realtime")
    @Import(ApiHealthTask.class)
    static class ServerOnly {

        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }

        @Bean
        SecurityFilterChain onlyOnePrivatePath(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(auth -> auth.requestMatchers("/api/private").denyAll()
                    .anyRequest().permitAll()).build();
        }

        @RestController
        static class Answers {

            @GetMapping("/api/answers/{status}")
            ResponseEntity<Void> answer(@PathVariable int status) {
                return ResponseEntity.status(status).build();
            }

            @GetMapping("/api/broken")
            void broken() {
                throw new IllegalStateException("broken on purpose");
            }
        }
    }
}
