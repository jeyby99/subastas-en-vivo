package com.liveauctions.api.shared.assistant;

import java.time.Duration;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * One thread that keeps the vector database up to date (GPW-153). It is not the thread of {@code @Scheduled}:
 * that one closes the auctions every second, and a provider that does not answer would stop it.
 */
@Component
@ConditionalOnAssistant
public class AssistantWorker implements AutoCloseable {

    static final int QUEUE_SIZE = 100;

    private static final Logger log = LoggerFactory.getLogger(AssistantWorker.class);

    private final ScheduledThreadPoolExecutor thread;
    private final Duration interval;

    AssistantWorker(@Value("${app.assistant.sync-interval:5m}") Duration interval) {
        this.interval = interval;
        thread = new ScheduledThreadPoolExecutor(1, work -> {
            Thread worker = new Thread(work, "assistant");
            worker.setDaemon(true);
            return worker;
        });
    }

    /** Now and at every interval. A failure waits for the next time. */
    public void repeat(String name, Runnable work) {
        thread.scheduleWithFixedDelay(() -> run(name, work), 0, interval.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** As soon as possible. When too much is waiting it does nothing, because the repeated work repairs it. */
    public void soon(String name, Runnable work) {
        if (thread.getQueue().size() < QUEUE_SIZE) {
            thread.execute(() -> run(name, work));
        }
    }

    private static void run(String name, Runnable work) {
        try {
            work.run();
        } catch (RuntimeException e) {
            log.warn("The assistant could not {}. It tries again later: {}", name, e.getMessage());
        }
    }

    @Override
    public void close() {
        thread.shutdownNow();
    }
}
