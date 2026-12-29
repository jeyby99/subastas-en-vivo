package com.liveauctions.api.shared.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * The client IP behind the API Gateway (GPW-200, point 4 of GPW-199). All the requests of the gateway
 * arrive from addresses of AWS, so the limits per client would count every visitor as one. The gateway
 * writes the address of the client in {@code X-Client-Ip} and proves who it is with the secret of
 * {@code X-Origin-Verify}. Without the right secret both headers are ignored: anyone can send them.
 *
 * <p>It runs first and changes {@code getRemoteAddr()}, so everything that counts by client IP gets
 * the right one without knowing about the gateway. An empty secret (no gateway) turns it off.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class GatewayClientAddressFilter extends OncePerRequestFilter {

    private final byte[] secret;

    GatewayClientAddressFilter(@Value("${app.gateway.secret:}") String secret) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String client = request.getHeader("X-Client-Ip");
        if (client == null || client.isBlank() || !comesFromTheGateway(request)) {
            chain.doFilter(request, response);
            return;
        }
        chain.doFilter(new HttpServletRequestWrapper(request) {
            @Override
            public String getRemoteAddr() {
                return client;
            }
        }, response);
    }

    /** Compares in constant time, so the time of the answer says nothing about the secret. */
    private boolean comesFromTheGateway(HttpServletRequest request) {
        String sent = request.getHeader("X-Origin-Verify");
        return secret.length > 0 && sent != null
                && MessageDigest.isEqual(secret, sent.getBytes(StandardCharsets.UTF_8));
    }
}
