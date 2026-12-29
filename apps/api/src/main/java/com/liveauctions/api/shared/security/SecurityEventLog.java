package com.liveauctions.api.shared.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Gives every request an ID and logs the answers an attacker would cause (OWASP A09, GPW-127):
 * failed sign-ins, denied requests and rate-limit hits. It reads the status of the answer, so a new
 * endpoint is covered without calling a logger.
 *
 * <p>The ID is always created here: a value sent by the client could forge or link log lines. It goes
 * to every log line of the request (MDC) and to the client in {@code X-Request-Id}. The e-mail, the
 * IP, the query string and the body are never logged.
 *
 * <p>It is not a bean: Spring Boot would also register it outside the security chain. It must run
 * after SecurityContextHolderFilter, which clears the signed-in user when the chain returns.
 */
class SecurityEventLog extends OncePerRequestFilter {

    static final String REQUEST_ID_HEADER = "X-Request-Id";

    private static final String REQUEST_ID = "requestId";
    /** Decodes the path like the controllers do: {@code /api/auth/%6Cogin} is also a sign-in. */
    private static final RequestMatcher SIGN_IN =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/auth/login");
    /** Few people use these routes, so each refused token is worth a line (GPW-146). */
    private static final RequestMatcher STAFF =
            PathPatternRequestMatcher.withDefaults().matcher(StaffSecurityConfiguration.STAFF_PATHS);
    private static final Logger log = LoggerFactory.getLogger(SecurityEventLog.class);
    /** Set by RequestLimitFilter (GPW-226) on a 429: writes, bids or reads. */
    private static final String LIMIT_GROUP = "rateLimitGroup";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String requestId = UUID.randomUUID().toString();
        response.setHeader(REQUEST_ID_HEADER, requestId);
        try (MDC.MDCCloseable ignored = MDC.putCloseable(REQUEST_ID, requestId)) {
            chain.doFilter(request, response);
            String event = eventOf(request, response.getStatus());
            if (event != null) {
                write(event, request, response.getStatus());
            }
        }
    }

    /** The CloudWatch alarm filters by these names: changing one also changes its metric filter. */
    private static String eventOf(HttpServletRequest request, int status) {
        return switch (status) {
            case HttpServletResponse.SC_UNAUTHORIZED ->
                    SIGN_IN.matches(request) ? "SIGN_IN_FAILED" : STAFF.matches(request) ? "ACCESS_DENIED" : null;
            case HttpServletResponse.SC_FORBIDDEN -> "ACCESS_DENIED";
            case 429 -> "RATE_LIMITED";
            default -> null;
        };
    }

    private static void write(String event, HttpServletRequest request, int status) {
        LoggingEventBuilder line = log.atWarn()
                .addKeyValue("event", event)
                .addKeyValue("status", status)
                .addKeyValue("method", request.getMethod())
                .addKeyValue("path", request.getRequestURI());
        if (request.getAttribute(LIMIT_GROUP) instanceof String group) {
            line = line.addKeyValue("limit", group);
        }
        Authentication user = SecurityContextHolder.getContext().getAuthentication();
        if (user instanceof JwtAuthenticationToken) {
            line = line.addKeyValue("userId", user.getName());
        }
        line.log("Security event {}", event);
    }
}
