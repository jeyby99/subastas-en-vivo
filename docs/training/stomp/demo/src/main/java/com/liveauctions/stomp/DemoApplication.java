package com.liveauctions.stomp;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

@SpringBootApplication
public class DemoApplication {
    public static void main(String[] args) {
        SpringApplication.run(DemoApplication.class, args);
    }
}

@Configuration
@EnableWebSocketMessageBroker
class StompConfig implements WebSocketMessageBrokerConfigurer {
    @Override public void registerStompEndpoints(StompEndpointRegistry endpoints) {
        endpoints.addEndpoint("/ws");
    }

    @Override public void configureMessageBroker(MessageBrokerRegistry broker) {
        broker.enableSimpleBroker("/topic");
    }
}

@RestController
class DemoBidController {
    private final SimpMessagingTemplate messaging;
    private final AtomicInteger revision = new AtomicInteger();

    DemoBidController(SimpMessagingTemplate messaging) {
        this.messaging = messaging;
    }

    @PostMapping("/demo/bids")
    @ResponseStatus(HttpStatus.ACCEPTED)
    synchronized void sendSample() {
        int version = revision.incrementAndGet();
        BigDecimal price = BigDecimal.valueOf(100L + 5L * version);
        messaging.convertAndSend("/topic/auctions/demo/price", Map.of(
            "auctionId", "demo", "version", version, "price", price
        ));
    }
}
