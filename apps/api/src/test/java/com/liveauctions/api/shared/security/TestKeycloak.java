package com.liveauctions.api.shared.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What the API needs from Keycloak (GPW-146): tokens signed by the realm and the address of its public
 * keys, until the test run ends. The key is new in every run, so the repository has none.
 */
public final class TestKeycloak {

    public static final String ISSUER = "http://localhost:8180/realms/live-auctions";
    static final String EMAIL = "staff@test.local";

    final RSAKey key = newKey();
    private final HttpServer server;

    public TestKeycloak() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        byte[] publicKeys = new JWKSet(key).toString().getBytes();
        server.createContext("/certs", exchange -> {
            exchange.sendResponseHeaders(200, publicKeys.length);
            exchange.getResponseBody().write(publicKeys);
            exchange.close();
        });
        server.start();
    }

    public String jwksUrl() {
        return "http://localhost:" + server.getAddress().getPort() + "/certs";
    }

    /** The access token of a staff member with ADMIN, as the realm of infra/keycloak gives it. */
    public String adminToken() {
        return sign(claims(), key);
    }

    static JWTClaimsSet.Builder claims() {
        return new JWTClaimsSet.Builder().issuer(ISSUER).audience(List.of("live-auctions-api", "account"))
                .subject(UUID.randomUUID().toString()).expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .claim("email", EMAIL).claim("realm_access", Map.of("roles", List.of("offline_access", "ADMIN")));
    }

    static String sign(JWTClaimsSet.Builder claims, RSAKey key) {
        try {
            SignedJWT token = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims.build());
            token.sign(new RSASSASigner(key));
            return token.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Always the same key id: a token of another key fails by its signature, not by its id. */
    static RSAKey newKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("test").generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }
}
