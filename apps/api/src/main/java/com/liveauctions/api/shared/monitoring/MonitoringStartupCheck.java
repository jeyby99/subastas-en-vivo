package com.liveauctions.api.shared.monitoring;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Sends one check event to Sentry when the API starts, only with app.monitoring.startup-check=true
 * (GPW-142). It proves the DSN, the environment and the alert e-mail of a server without adding an
 * endpoint that could be called from outside. Turn it on for one restart, then off again.
 */
@Component
@ConditionalOnProperty(name = "app.monitoring.startup-check", havingValue = "true")
class MonitoringStartupCheck {

    static final String MESSAGE = "Sentry check from live-auctions-api";

    private static final Logger log = LoggerFactory.getLogger(MonitoringStartupCheck.class);

    @EventListener(ApplicationReadyEvent.class)
    void sendCheckEvent() {
        // Logged at ERROR, the same way as a real failure, so the check covers the whole path to Sentry.
        log.error(MESSAGE);
    }
}
