package com.liveauctions.api.shared.valkey;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.ClientOptions.DisconnectedBehavior;
import io.lettuce.core.RedisURI;
import io.lettuce.core.SocketOptions;
import java.time.Duration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

/** Opens connections to Valkey that never make a request wait long when it does not answer. */
public final class ValkeyConnections {

    private static final Duration TIMEOUT = Duration.ofSeconds(1);

    private ValkeyConnections() {
    }

    /**
     * It connects with the first command, so the API also starts without Valkey. The caller closes it with
     * {@code destroy()}, and keeps it private: as a bean it would be part of {@code /actuator/health}.
     */
    public static LettuceConnectionFactory open(String url) {
        RedisURI address = address(url);
        var client = LettuceClientConfiguration.builder().commandTimeout(TIMEOUT)
                .clientOptions(ClientOptions.builder()
                        .disconnectedBehavior(DisconnectedBehavior.REJECT_COMMANDS)
                        .socketOptions(SocketOptions.builder().connectTimeout(TIMEOUT).build())
                        .build());
        if (address.isSsl()) {
            client.useSsl();
        }
        var connections = new LettuceConnectionFactory(
                LettuceConnectionFactory.createRedisConfiguration(address), client.build());
        connections.afterPropertiesSet();
        connections.start();
        return connections;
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
