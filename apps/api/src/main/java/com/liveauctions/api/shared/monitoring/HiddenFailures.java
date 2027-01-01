package com.liveauctions.api.shared.monitoring;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * The requests that failed although their status is 200 (GPW-156). GraphQL answers so when a query fails inside,
 * and without this count the alarm of GPW-91 would never see it.
 */
@Component
public class HiddenFailures {

    static final String METER = "api.hidden.failures";

    private final MeterRegistry registry;

    public HiddenFailures(MeterRegistry registry) {
        this.registry = registry;
    }

    /** Once for each request, with any number of errors. */
    public void count() {
        registry.counter(METER).increment();
    }
}
