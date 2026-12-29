package com.liveauctions.api.shared.realtime;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.ClientOptions.DisconnectedBehavior;
import io.lettuce.core.RedisURI;
import io.lettuce.core.SocketOptions;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.util.MimeTypeUtils;

/**
 * Event fan-out through Valkey (ADR-0006). Each event goes first to the screens of this instance and then
 * to a Valkey channel, where the other instances read it for theirs. So without Valkey each instance still
 * tells its own screens. An event lost there is not sent again: the others catch up with the next one or a reload.
 */
class SharedLiveMessages implements LiveMessages, SmartLifecycle {

    static final String CHANNEL = "live-auctions:events";
    private static final Logger log = LoggerFactory.getLogger(SharedLiveMessages.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(1);
    private static final Duration RETRY = Duration.ofSeconds(5);
    private static final int WAITING_EVENTS = 1000;

    /** Valkey also gives each event back to who sent it; this name tells them apart. */
    private final String instance = UUID.randomUUID().toString();
    private final SimpMessagingTemplate screens;
    private final LettuceConnectionFactory connections;
    private final StringRedisTemplate valkey;
    private final RedisMessageListenerContainer listener = new RedisMessageListenerContainer();
    private final ThreadPoolExecutor sender = oneThread("live-events-out");
    private final ThreadPoolExecutor receiver = oneThread("live-events-in");
    private final Thread connector = new Thread(this::listen, "live-events-connect");
    /** The last event of each instance: if Valkey cuts a connection that is opening, the client can subscribe twice. */
    private final Map<String, Long> lastReceived = new ConcurrentHashMap<>();
    private long lastSent; // only the thread of "sender" uses it
    private volatile boolean running;

    SharedLiveMessages(SimpMessagingTemplate screens, RedisURI address) {
        this.screens = screens;
        var client = LettuceClientConfiguration.builder().commandTimeout(TIMEOUT)
                .clientOptions(ClientOptions.builder()
                        .disconnectedBehavior(DisconnectedBehavior.REJECT_COMMANDS)
                        .socketOptions(SocketOptions.builder().connectTimeout(TIMEOUT).build())
                        .build());
        if (address.isSsl()) {
            client.useSsl();
        }
        connections = new LettuceConnectionFactory(LettuceConnectionFactory.createRedisConfiguration(address), client.build());
        connections.afterPropertiesSet();
        valkey = new StringRedisTemplate(connections);
        listener.setConnectionFactory(connections);
        listener.setTaskExecutor(receiver);
        listener.addMessageListener((message, pattern) -> receive(new String(message.getBody(), StandardCharsets.UTF_8)),
                new ChannelTopic(CHANNEL));
        listener.afterPropertiesSet();
    }

    @Override
    public void send(String destination, Object event) {
        Message<?> message = screens.getMessageConverter().toMessage(event, null);
        screens.send(destination, message);
        String json = new String((byte[]) message.getPayload(), StandardCharsets.UTF_8);
        sender.execute(() -> share(destination + "\n" + json));
    }

    private void share(String text) {
        try {
            valkey.convertAndSend(CHANNEL, instance + "\n" + ++lastSent + "\n" + text);
        } catch (RuntimeException e) {
            log.warn("The other instances did not get a live event: {}", e.toString());
        }
    }

    void receive(String text) {
        String[] parts = text.split("\n", 4);
        if (parts.length == 4 && !parts[0].equals(instance) && isNew(parts[0], Long.parseLong(parts[1]))) {
            screens.send(parts[2], MessageBuilder.withPayload(parts[3].getBytes(StandardCharsets.UTF_8))
                    .setHeader(MessageHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON).build());
        }
    }

    private boolean isNew(String sender, long number) {
        Long last = lastReceived.get(sender);
        if (last != null && number <= last) {
            return false;
        }
        lastReceived.put(sender, number);
        return true;
    }

    /** The first connection is tried until it works. After that, the client connects and subscribes again by itself. */
    private void listen() {
        while (running) {
            try {
                listener.start();
                log.info("Sharing the live events with the other instances");
                return;
            } catch (RuntimeException e) {
                log.warn("Without Valkey, this instance does not get the events of the others: {}", e.toString());
                listener.stop();
            }
            try {
                Thread.sleep(RETRY.toMillis());
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /** One thread keeps the order, and a slow Valkey never delays a bid. When the queue is full, the oldest is lost. */
    private static ThreadPoolExecutor oneThread(String name) {
        return new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(WAITING_EVENTS),
                task -> new Thread(task, name), new ThreadPoolExecutor.DiscardOldestPolicy());
    }

    /** Connects in the background: the API also starts, and sells, without Valkey. */
    @Override
    public void start() {
        running = true;
        connections.start();
        connector.start();
    }

    @Override
    public void stop() {
        running = false;
        connector.interrupt();
        sender.shutdown();
        try {
            connector.join(TIMEOUT.toMillis() * 3);
            if (!sender.awaitTermination(TIMEOUT.toMillis() * 2, TimeUnit.MILLISECONDS)) {
                sender.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        listener.stop();
        receiver.shutdownNow();
        connections.destroy();
    }

    /** Before the web server, so it stops after it: the last bids of an instance that is replaced are also shared. */
    @Override
    public int getPhase() {
        return 0;
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
