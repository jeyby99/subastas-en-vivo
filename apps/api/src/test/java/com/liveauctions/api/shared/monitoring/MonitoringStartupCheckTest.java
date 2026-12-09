package com.liveauctions.api.shared.monitoring;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class MonitoringStartupCheckTest {

    private final ApplicationContextRunner context =
            new ApplicationContextRunner().withUserConfiguration(MonitoringStartupCheck.class);

    @Test
    void isOffByDefault() {
        context.run(app -> assertThat(app).doesNotHaveBean(MonitoringStartupCheck.class));
    }

    @Test
    void isOnOnlyWhenTheEnvironmentAsksForIt() {
        context.withPropertyValues("app.monitoring.startup-check=true")
                .run(app -> assertThat(app).hasSingleBean(MonitoringStartupCheck.class));
    }

    @Test
    void logsOneErrorThatSentryReports(CapturedOutput output) {
        new MonitoringStartupCheck().sendCheckEvent();

        assertThat(output).contains("ERROR").contains(MonitoringStartupCheck.MESSAGE);
        assertThat(MonitoringStartupCheck.MESSAGE).isEqualTo("Sentry check from live-auctions-api");
    }
}
