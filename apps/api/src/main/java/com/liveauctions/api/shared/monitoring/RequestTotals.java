package com.liveauctions.api.shared.monitoring;

import java.time.Duration;

/** Requests, how many of them failed (a 5xx or HiddenFailures), and the time they took in total. */
record RequestTotals(long requests, long serverErrors, Duration time) {

    static final RequestTotals NONE = new RequestTotals(0, 0, Duration.ZERO);

    RequestTotals minus(RequestTotals earlier) {
        return new RequestTotals(requests - earlier.requests, serverErrors - earlier.serverErrors,
                time.minus(earlier.time));
    }

    long averageMillis() {
        return requests == 0 ? 0 : time.toMillis() / requests;
    }
}
