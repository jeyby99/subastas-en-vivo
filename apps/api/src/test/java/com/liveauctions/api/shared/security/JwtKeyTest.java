package com.liveauctions.api.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.util.Base64;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/**
 * GPW-120, OWASP A04: the API refuses to start with a weak signing key or with a key from the
 * repository. A short key makes the JWTs easy to forge; a key in the repository is known to anyone
 * who can read it, so every environment must bring its own in APP_JWT_SECRET.
 */
class JwtKeyTest {

    private final SecurityConfiguration configuration = new SecurityConfiguration();

    private static String base64OfBytes(int length) {
        return Base64.getEncoder().encodeToString(new byte[length]);
    }

    @Test
    void refusesAKeyShorterThan32Bytes() {
        assertThatThrownBy(() -> configuration.jwtKey(base64OfBytes(31)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 32 bytes");
    }

    @Test
    void acceptsA32ByteKey() {
        assertThat(configuration.jwtKey(base64OfBytes(32)).getEncoded()).hasSize(32);
    }

    @Test
    void readsTheKeyOnlyFromTheEnvironmentWithNoDefault() throws Exception {
        Properties properties = new Properties();
        try (InputStream in = getClass().getResourceAsStream("/application.properties")) {
            properties.load(in);
        }
        // No ":default" after the variable name: without APP_JWT_SECRET the context does not start.
        assertThat(properties.getProperty("app.jwt.secret")).isEqualTo("${APP_JWT_SECRET}");
    }
}
