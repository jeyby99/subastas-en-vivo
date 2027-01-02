package com.liveauctions.api.shared.monitoring;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * Reads the meter that Spring Boot Actuator keeps in memory for every request (GPW-91). Its numbers
 * start from zero with the API and only grow.
 */
class HttpRequestMeter {

    private static final String METER = "http.server.requests";

    private final MeterRegistry registry;

    HttpRequestMeter(MeterRegistry registry) {
        this.registry = registry;
    }

    RequestTotals sinceTheStart() {
        long requests = 0;
        long serverErrors = 0;
        Duration time = Duration.ZERO;
        for (Timer timer : registry.find(METER).timers()) {
            if (!isForTheApi(timer)) {
                continue;
            }
            long count = timer.count();
            requests += count;
            if (timer.getId().getTag("status").startsWith("5")) {
                serverErrors += count;
            }
            time = time.plusNanos((long) timer.totalTime(TimeUnit.NANOSECONDS));
        }
        for (Counter hidden : registry.find(HiddenFailures.METER).counters()) {
            serverErrors += (long) hidden.count();
        }
        return new RequestTotals(requests, serverErrors, time);
    }

    /**
     * Leaves out the health checks, the live channel and SOAP, which answers 500 also when the client is
     * wrong (GPW-158): anyone could start the alarm. A request that ends before it reaches a
     * controller has a word such as UNKNOWN instead of a route: it counts, because it may be a failure.
     */
    private static boolean isForTheApi(Timer timer) {
        String route = timer.getId().getTag("uri");
        return !route.startsWith("/") || (route.startsWith("/api/") && !route.equals(SoapRoute.PATH));
    }
}
