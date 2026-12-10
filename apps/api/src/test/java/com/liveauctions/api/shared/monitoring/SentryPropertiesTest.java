package com.liveauctions.api.shared.monitoring;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

/** GPW-142: Sentry is off without a DSN and never sends personal data or request bodies. */
class SentryPropertiesTest {

    private static Properties properties() throws IOException {
        return PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"));
    }

    @Test
    void readsTheDsnAndTheEnvironmentFromTheServer() throws IOException {
        Properties properties = properties();

        assertThat(properties.getProperty("sentry.dsn")).isEqualTo("${SENTRY_DSN:}");
        assertThat(properties.getProperty("sentry.environment")).isEqualTo("${SENTRY_ENVIRONMENT:local}");
        assertThat(properties.getProperty("app.monitoring.startup-check"))
                .isEqualTo("${APP_MONITORING_STARTUP_CHECK:false}");
    }

    @Test
    void sendsNoPersonalDataAndNoTracing() throws IOException {
        Properties properties = properties();

        assertThat(properties.getProperty("sentry.send-default-pii")).isEqualTo("false");
        assertThat(properties.getProperty("sentry.max-request-body-size")).isEqualTo("none");
        assertThat(properties.getProperty("sentry.logging.minimum-event-level")).isEqualTo("error");
        assertThat(properties).doesNotContainKeys("sentry.traces-sample-rate", "sentry.enable-tracing");
    }
}
