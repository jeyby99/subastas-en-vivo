package com.liveauctions.api.shared.security;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Who may open Swagger UI and the OpenAPI document (GPW-132). This chain runs before the JWT chain
 * and only for the docs paths, so the two logins never mix: a JWT does not open the docs, and the
 * docs login does not call the API.
 *
 * <ul>
 *   <li>Docs on (APP_DOCS_ENABLED=true, local and QA): HTTP Basic with the one user of
 *       APP_DOCS_USER and APP_DOCS_PASSWORD.</li>
 *   <li>Docs off (the default, and PROD): every docs path answers 404, with or without
 *       credentials, as if it did not exist.</li>
 * </ul>
 */
@Configuration
class DocsSecurityConfiguration {

    /** Swagger UI, its static files and the OpenAPI JSON all live here (application.properties). */
    static final String[] DOCS_PATHS = {"/api/docs", "/api/docs/**"};

    private static final String REALM = "Live Auctions API docs";

    @Bean
    @Order(1)
    SecurityFilterChain docsFilterChain(HttpSecurity http,
                                        @Value("${app.docs.enabled}") boolean enabled,
                                        @Value("${app.docs.user}") String user,
                                        @Value("${app.docs.password}") String password) throws Exception {
        http
                .securityMatcher(DOCS_PATHS)
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));

        if (!enabled) {
            AuthenticationEntryPoint notFound = (request, response, exception) -> notFound(response);
            return http
                    .authorizeHttpRequests(auth -> auth.anyRequest().denyAll())
                    .exceptionHandling(errors -> errors
                            .authenticationEntryPoint(notFound)
                            .accessDeniedHandler((request, response, exception) -> notFound(response)))
                    .build();
        }

        AuthenticationEntryPoint askForLogin = (request, response, exception) -> {
            response.setHeader("WWW-Authenticate", "Basic realm=\"" + REALM + "\", charset=\"UTF-8\"");
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "UNAUTHORIZED",
                    "Sign in with the docs user to open the API documentation.");
        };
        return http
                .authenticationManager(docsLogin(user, password))
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                .httpBasic(basic -> basic.realmName(REALM).authenticationEntryPoint(askForLogin))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(askForLogin))
                .build();
    }

    /**
     * One in-memory user, local to this chain (not a bean), so it never becomes a login for the API.
     * The password is kept only as a BCrypt hash. Missing values stop the start: docs that are on must
     * never be open without a login.
     */
    static AuthenticationManager docsLogin(String user, String password) {
        if (user == null || user.isBlank() || password == null || password.isBlank()) {
            throw new IllegalStateException(
                    "APP_DOCS_ENABLED=true needs APP_DOCS_USER and APP_DOCS_PASSWORD in the environment");
        }
        PasswordEncoder encoder = new BCryptPasswordEncoder();
        InMemoryUserDetailsManager users = new InMemoryUserDetailsManager(
                User.withUsername(user).password(encoder.encode(password)).roles("DOCS").build());
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(users);
        provider.setPasswordEncoder(encoder);
        return new ProviderManager(provider);
    }

    private static void notFound(HttpServletResponse response) throws IOException {
        writeError(response, HttpServletResponse.SC_NOT_FOUND, "NOT_FOUND", "This page does not exist.");
    }

    /** Same body as ApiError, written by hand because these answers happen before the controllers. */
    private static void writeError(HttpServletResponse response, int status, String code, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"code\":\"" + code + "\",\"message\":\"" + message + "\",\"params\":{}}");
    }
}
