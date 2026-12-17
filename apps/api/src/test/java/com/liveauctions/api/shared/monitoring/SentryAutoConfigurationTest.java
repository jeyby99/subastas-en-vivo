package com.liveauctions.api.shared.monitoring;

import static org.assertj.core.api.Assertions.assertThat;

import io.sentry.Sentry;
import io.sentry.SentryOptions.RequestSize;
import io.sentry.spring.boot4.SentryAutoConfiguration;
import io.sentry.spring.boot4.SentryLogbackAppenderAutoConfiguration;
import io.sentry.spring.boot4.SentryProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** GPW-142: the API starts with or without a DSN, and the settings of application.properties apply. */
class SentryAutoConfigurationTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    SentryAutoConfiguration.class, SentryLogbackAppenderAutoConfiguration.class))
            .withPropertyValues(
                    "sentry.environment=qa",
                    "sentry.send-default-pii=false",
                    "sentry.max-request-body-size=none",
                    "sentry.logging.minimum-event-level=error");

    @AfterEach
    void closeSentry() {
        Sentry.close();
    }

    @Test
    void startsWithSentryOffWhenTheDsnIsEmpty() {
        context.withPropertyValues("sentry.dsn=").run(app -> {
            assertThat(app).hasNotFailed();
            assertThat(Sentry.isEnabled()).isFalse();
        });
    }

    @Test
    void appliesThePrivacyAndLoggingSettingsWhenTheDsnIsSet() {
        context.withPropertyValues("sentry.dsn=https://public-key@o0.ingest.sentry.io/0").run(app -> {
            assertThat(app).hasNotFailed();
            SentryProperties options = app.getBean(SentryProperties.class);

            assertThat(Sentry.isEnabled()).isTrue();
            assertThat(options.getEnvironment()).isEqualTo("qa");
            assertThat(options.isSendDefaultPii()).isFalse();
            assertThat(options.getMaxRequestBodySize()).isEqualTo(RequestSize.NONE);
            assertThat(options.getLogging().getMinimumEventLevel()).hasToString("ERROR");
            assertThat(options.isTracingEnabled()).isFalse();
        });
    }
}
