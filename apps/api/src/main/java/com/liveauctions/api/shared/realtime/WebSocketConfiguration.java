package com.liveauctions.api.shared.realtime;

import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * STOMP over WebSocket at /ws. Clients only subscribe to /topic/...; the server is the only publisher.
 * Same allowed origins as the REST API (app.cors.allowed-origins).
 */
@Configuration
@EnableWebSocketMessageBroker
class WebSocketConfiguration implements WebSocketMessageBrokerConfigurer {

    /**
     * How often the server sends a heartbeat and how often it expects one, in milliseconds. The browser
     * may run the timers of a background tab only once a minute, and the server disconnects a client after
     * three silent intervals: with 10 seconds it would disconnect a buyer who looks at another tab.
     */
    private static final long[] HEARTBEAT = {10_000, 60_000};

    private final List<String> allowedOrigins;
    private final TaskScheduler scheduler;

    /** Spring creates this scheduler from this same configuration, so it can only be injected lazily. */
    WebSocketConfiguration(@Value("${app.cors.allowed-origins}") List<String> allowedOrigins,
            @Lazy @Qualifier("messageBrokerTaskScheduler") TaskScheduler scheduler) {
        this.allowedOrigins = allowedOrigins;
        this.scheduler = scheduler;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws").setAllowedOrigins(allowedOrigins.toArray(String[]::new));
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        // In-memory broker: right for one API instance. With two replicas it needs sticky sessions,
        // and Sprint 3 replaces it with a broker relay so every instance sees every event.
        // Heartbeats (GPW-199, point 8): the proxies do not close a quiet room, and each side notices when
        // the other is gone. Without them the server answers "0,0" and the client sends none either.
        registry.enableSimpleBroker("/topic").setHeartbeatValue(HEARTBEAT).setTaskScheduler(scheduler);
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ServerOnlyEvents());
    }

    /** A client SEND could push a fake price to everyone else, so the server refuses it. */
    private static final class ServerOnlyEvents implements ChannelInterceptor {

        @Override
        public Message<?> preSend(Message<?> message, MessageChannel channel) {
            StompHeaderAccessor stomp = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
            if (stomp != null && StompCommand.SEND.equals(stomp.getCommand())) {
                throw new MessagingException(message, "Clients cannot send messages to the broker.");
            }
            return message;
        }
    }
}