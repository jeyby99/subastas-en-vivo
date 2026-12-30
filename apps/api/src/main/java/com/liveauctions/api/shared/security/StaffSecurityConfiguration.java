package com.liveauctions.api.shared.security;

import static com.liveauctions.api.shared.security.SecurityConfiguration.writeError;

import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtAudienceValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.context.SecurityContextHolderFilter;

/**
 * Who may call the staff routes (GPW-146): people of the team who signed in with Keycloak and have its
 * role ADMIN. This chain runs before the one of buyers and sellers and only for these paths, with its own
 * keys, so a token of one side does not work on the other.
 *
 * <ul>
 *   <li>Staff on (APP_STAFF_ISSUER has a value): every route needs a Keycloak token with ADMIN.</li>
 *   <li>Staff off (the default, QA and PROD): every route answers 404, with or without a token.</li>
 * </ul>
 */
@Configuration
class StaffSecurityConfiguration {

    static final String STAFF_PATHS = "/api/admin/**";

    /** The realm adds it to the tokens of the staff client (infra/keycloak), and to no other. */
    private static final String AUDIENCE = "live-auctions-api";

    @Bean
    @Order(2)
    SecurityFilterChain staffFilterChain(HttpSecurity http,
                                         @Value("${app.staff.issuer}") String issuer,
                                         @Value("${app.staff.jwks-url}") String jwksUrl) throws Exception {
        http
                .securityMatcher(STAFF_PATHS)
                .csrf(csrf -> csrf.disable())
                .addFilterAfter(new SecurityEventLog(), SecurityContextHolderFilter.class)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));

        if (issuer.isBlank()) {
            return http
                    .authorizeHttpRequests(auth -> auth.anyRequest().denyAll())
                    .exceptionHandling(errors -> errors.authenticationEntryPoint((request, response, exception) ->
                            writeError(response, HttpServletResponse.SC_NOT_FOUND, "NOT_FOUND",
                                    "This page does not exist.")))
                    .build();
        }

        AuthenticationEntryPoint unauthorized = (request, response, exception) -> {
            response.setHeader("WWW-Authenticate", "Bearer");
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "UNAUTHORIZED", "Sign in to continue.");
        };
        AccessDeniedHandler forbidden = (request, response, exception) ->
                writeError(response, HttpServletResponse.SC_FORBIDDEN, "FORBIDDEN",
                        "You do not have permission to do this.");
        JwtAuthenticationConverter roles = new JwtAuthenticationConverter();
        roles.setJwtGrantedAuthoritiesConverter(StaffSecurityConfiguration::realmRoles);
        return http
                .authorizeHttpRequests(auth -> auth.anyRequest().hasRole("ADMIN"))
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.decoder(staffDecoder(issuer, jwksUrl)).jwtAuthenticationConverter(roles))
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler(forbidden))
                .build();
    }

    /**
     * Not a bean: it would replace the decoder of buyers and sellers. It asks Keycloak for the public keys
     * on the first token, not at the start, and accepts only RS256, the algorithm of the realm.
     */
    private static JwtDecoder staffDecoder(String issuer, String jwksUrl) {
        if (jwksUrl.isBlank()) {
            throw new IllegalStateException("APP_STAFF_ISSUER needs APP_STAFF_JWKS_URL in the environment");
        }
        JwtTimestampValidator expiry = new JwtTimestampValidator(Duration.ofSeconds(60));
        expiry.setAllowEmptyExpiryClaim(false);
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwksUrl).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithValidators(
                expiry, new JwtIssuerValidator(issuer), new JwtAudienceValidator(AUDIENCE)));
        return decoder;
    }

    /** Turns "realm_access": {"roles": ["ADMIN"]} into ROLE_ADMIN. Any other shape gives no role. */
    private static Collection<GrantedAuthority> realmRoles(Jwt token) {
        if (token.getClaims().get("realm_access") instanceof Map<?, ?> access
                && access.get("roles") instanceof Collection<?> roles) {
            return roles.stream().<GrantedAuthority>map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList();
        }
        return List.of();
    }
}
