package com.liveauctions.api.payment.adapter.out.monitoring;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.jayway.jsonpath.JsonPath;
import com.liveauctions.api.payment.domain.PaymentAttempt;
import com.liveauctions.api.payment.domain.PaymentStatus;
import com.liveauctions.api.payment.domain.SavedCard;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.logging.logback.StructuredLogEncoder;
import org.springframework.core.env.Environment;
import org.springframework.core.env.StandardEnvironment;

/** GPW-91, criterion 3: the line that the alarm counts, encoded as in QA and PROD. */
class ChargeFailedLogTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(ChargeFailedLog.class);
    private final ListAppender<ILoggingEvent> lines = new ListAppender<>();

    @BeforeEach
    void listen() {
        lines.start();
        logger.addAppender(lines);
    }

    @AfterEach
    void stopListening() {
        logger.detachAppender(lines);
    }

    @Test
    void writesOneLineWithTheAuctionTheAttemptAndTheReason() {
        PaymentAttempt attempt = new PaymentAttempt(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1,
                PaymentStatus.FAILED, new BigDecimal("125.50"), "usd", new SavedCard("cus_sara", "pm_sara"),
                "pi_1", Instant.parse("2026-12-08T15:00:00Z"), null);

        new ChargeFailedLog().chargeFailed(attempt, "declined");

        assertThat(lines.list).hasSize(1);
        String json = encode(lines.list.get(0));
        Map<String, Object> line = JsonPath.parse(json).read("$");
        assertThat(line)
                .containsEntry("event", "CHARGE_FAILED")
                .containsEntry("level", "WARN")
                .containsEntry("auctionId", attempt.auctionId().toString())
                .containsEntry("attemptId", attempt.id().toString())
                .containsEntry("reason", "declined");
        assertThat(json).doesNotContain("cus_sara").doesNotContain("pm_sara").doesNotContain("125.50");
    }

    /** The encoder reads the Spring environment from its logger context: here, an empty one of its own. */
    private static String encode(ILoggingEvent event) {
        LoggerContext context = new LoggerContext();
        context.putObject(Environment.class.getName(), new StandardEnvironment());
        StructuredLogEncoder encoder = new StructuredLogEncoder();
        encoder.setContext(context);
        encoder.setFormat("logstash");
        encoder.start();
        return new String(encoder.encode(event), StandardCharsets.UTF_8);
    }
}
