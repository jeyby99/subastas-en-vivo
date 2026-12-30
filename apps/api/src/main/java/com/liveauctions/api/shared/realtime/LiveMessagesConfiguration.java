package com.liveauctions.api.shared.realtime;

import io.lettuce.core.RedisURI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.SimpMessagingTemplate;

/** With APP_VALKEY_URL the instances share their events. Without it there is only one, as in the first QA and PROD. */
@Configuration
class LiveMessagesConfiguration {

    @Bean
    LiveMessages liveMessages(SimpMessagingTemplate screens, @Value("${app.valkey.url}") String url) {
        return url.isBlank() ? screens::convertAndSend : new SharedLiveMessages(screens, address(url));
    }

    private static RedisURI address(String url) {
        try {
            return RedisURI.create(url);
        } catch (IllegalArgumentException e) {
            // Without the cause: its message has the address, which can carry a password.
            throw new IllegalStateException("APP_VALKEY_URL must look like rediss://host:6379");
        }
    }
}
