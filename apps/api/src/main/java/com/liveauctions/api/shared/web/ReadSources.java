package com.liveauctions.api.shared.web;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Tells which storage answered a query (GPW-227, decision 8): to the client in {@code X-Read-Source},
 * and to the team in one log line per minute with the counts.
 */
@Component
public class ReadSources {

    public enum Source { CACHE, REPLICA, PRIMARY }

    static final String HEADER = "X-Read-Source";
    private static final Logger log = LoggerFactory.getLogger(ReadSources.class);

    private final Map<Source, AtomicLong> counts = new EnumMap<>(Source.class);

    public ReadSources() {
        for (Source source : Source.values()) {
            counts.put(source, new AtomicLong());
        }
    }

    /** When one request makes two queries, the header names the last one. Outside a request it only counts. */
    public void answeredBy(Source source) {
        counts.get(source).incrementAndGet();
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes request
                && request.getResponse() != null) {
            request.getResponse().setHeader(HEADER, source.name().toLowerCase(Locale.ROOT));
        }
    }

    @Scheduled(fixedRate = 60_000, initialDelay = 60_000)
    void logCounts() {
        long cache = counts.get(Source.CACHE).getAndSet(0);
        long replica = counts.get(Source.REPLICA).getAndSet(0);
        long primary = counts.get(Source.PRIMARY).getAndSet(0);
        if (cache + replica + primary > 0) {
            log.info("Queries in the last minute: {} from the cache, {} from the replica, {} from the primary",
                    cache, replica, primary);
        }
    }
}
