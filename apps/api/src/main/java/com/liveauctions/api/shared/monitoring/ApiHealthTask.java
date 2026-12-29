package com.liveauctions.api.shared.monitoring;

import com.liveauctions.api.shared.monitoring.ApiHealth.Report;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.InstantSource;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.socket.config.WebSocketMessageBrokerStats;

/**
 * Reads the requests every minute and writes the lines of GPW-91, in the format of the security events
 * of GPW-127. The CloudWatch alarm filters by the name of the event: changing it also changes its
 * metric filter. The lines have only numbers. Each instance counts its own requests.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class ApiHealthTask {

    private static final String ERROR_RATE_HIGH = "ERROR_RATE_HIGH";
    private static final String API_STATS = "API_STATS";
    private static final String MESSAGE = "API event {}";
    private static final Logger log = LoggerFactory.getLogger(ApiHealthTask.class);

    private final HttpRequestMeter meter;
    private final WebSocketMessageBrokerStats live;
    private final ApiHealth health;

    ApiHealthTask(MeterRegistry registry, WebSocketMessageBrokerStats live, InstantSource clock) {
        this.meter = new HttpRequestMeter(registry);
        this.live = live;
        this.health = new ApiHealth(clock);
    }

    @Scheduled(initialDelay = 1, fixedRate = 1, timeUnit = TimeUnit.MINUTES)
    void checkTheLastMinutes() {
        Report report = health.check(meter.sinceTheStart());
        if (report.errorRateHigh()) {
            line(Level.WARN, ERROR_RATE_HIGH, report.lastFiveMinutes()).log(MESSAGE, ERROR_RATE_HIGH);
        }
        if (report.statsDue()) {
            line(Level.INFO, API_STATS, report.lastFiveMinutes())
                    .addKeyValue("averageMs", report.lastFiveMinutes().averageMillis())
                    .addKeyValue("liveConnections", live.getWebSocketSessionStats().getWebSocketSessions())
                    .log(MESSAGE, API_STATS);
        }
    }

    private static LoggingEventBuilder line(Level level, String event, RequestTotals totals) {
        return log.atLevel(level)
                .addKeyValue("event", event)
                .addKeyValue("requests", totals.requests())
                .addKeyValue("serverErrors", totals.serverErrors());
    }
}
