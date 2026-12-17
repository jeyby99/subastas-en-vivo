package com.liveauctions.api.shared.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.TestcontainersConfiguration;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/**
 * GPW-120 controls that only show up on a real HTTP port, as behind Nginx: the client IP that Tomcat
 * takes from X-Forwarded-For, and the origin check of the WebSocket handshake.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class ClientFacingSecurityTest {

    /** Default of app.security.sign-in.max-failures-per-client. */
    private static final int MAXIMUM_FAILURES_PER_CLIENT = 20;

    @LocalServerPort
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();

    private HttpResponse<String> signInFrom(String clientIp) throws Exception {
        String body = """
                {"email": "nobody-%s@test.local", "password": "wrong-password"}
                """.formatted(UUID.randomUUID());
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auth/login"))
                .header("Content-Type", "application/json")
                // What Nginx adds. The test connects from 127.0.0.1, a private proxy Tomcat trusts.
                .header("X-Forwarded-For", clientIp)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void blocksAClientIpThatFailsWithManyEmailsAndNotTheOthers() throws Exception {
        for (int i = 0; i < MAXIMUM_FAILURES_PER_CLIENT; i++) {
            assertThat(signInFrom("198.51.100.23").statusCode()).isEqualTo(401);
        }

        HttpResponse<String> blocked = signInFrom("198.51.100.23");
        assertThat(blocked.statusCode()).isEqualTo(429);
        assertThat(blocked.body()).contains("TOO_MANY_ATTEMPTS");

        assertThat(signInFrom("198.51.100.24").statusCode()).isEqualTo(401);
    }

    /** Sends a WebSocket handshake by hand and returns the status line of the answer. */
    private String webSocketHandshakeFrom(String origin) throws Exception {
        try (Socket socket = new Socket("localhost", port)) {
            socket.setSoTimeout(5_000);
            String handshake = String.join("\r\n",
                    "GET /ws HTTP/1.1",
                    "Host: localhost:" + port,
                    "Upgrade: websocket",
                    "Connection: Upgrade",
                    "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==",
                    "Sec-WebSocket-Version: 13",
                    "Origin: " + origin,
                    "", "");
            OutputStream out = socket.getOutputStream();
            out.write(handshake.getBytes(StandardCharsets.US_ASCII));
            out.flush();
            BufferedReader in = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            return in.readLine();
        }
    }

    @Test
    void acceptsTheWebSocketFromAnAllowedOriginAndRefusesAnUnknownOne() throws Exception {
        assertThat(webSocketHandshakeFrom("app://web")).startsWith("HTTP/1.1 101");
        assertThat(webSocketHandshakeFrom("https://evil.example")).startsWith("HTTP/1.1 403");
    }
}
