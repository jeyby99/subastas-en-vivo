package com.liveauctions.api.shared.ratelimit;

import com.liveauctions.api.shared.web.ApiError;
import com.liveauctions.api.shared.web.ClientAddress;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Request limits of GPW-226: 10 writes a minute per host, 10 bids a minute per signed-in user and
 * 100 reads a minute per host, each in a fixed minute. A rejected request gets 429 TOO_MANY_REQUESTS
 * with Retry-After and never reaches a use case. It runs after Spring Security (a servlet filter with
 * the lowest order), so the user of a bid is known and the CORS headers are already set.
 *
 * <p>It writes no log line: the host is an IP, which the application log never has (GPW-127). The
 * {@code RATE_LIMITED} line of SecurityEventLog reads the rejected group from a request attribute.
 */
@Component
@ConditionalOnProperty(name = "app.rate-limit.enabled", havingValue = "true")
class RequestLimitFilter extends OncePerRequestFilter {

    /** Read by SecurityEventLog, which is in another package. */
    static final String GROUP_ATTRIBUTE = "rateLimitGroup";
    /** The matchers decode the path like the controllers do: {@code /api/auth/%6Cogin} is also a sign-in. */
    private static final RequestMatcher BIDS = matcher(HttpMethod.POST, "/api/auctions/{id}/bids");
    private static final RequestMatcher WRITES = new OrRequestMatcher(BIDS,
            matcher(HttpMethod.POST, "/api/auth/register"),
            matcher(HttpMethod.POST, "/api/auth/login"),
            matcher(HttpMethod.POST, "/api/auctions"),
            matcher(HttpMethod.POST, "/api/auctions/suggestion"), // GPW-152
            matcher(HttpMethod.POST, "/api/payments/card-registrations"), // GPW-237
            matcher(HttpMethod.POST, "/api/assistant/auction-search"), // GPW-153
            matcher(HttpMethod.POST, "/api/assistant/questions"));
    /**
     * Spring also answers HEAD with the GET controllers. SOAP (GPW-158) and GraphQL (GPW-156) only read, but
     * always with POST.
     */
    private static final RequestMatcher READS = new OrRequestMatcher(matcher(HttpMethod.GET, "/api/**"),
            matcher(HttpMethod.HEAD, "/api/**"), matcher(HttpMethod.POST, "/api/soap/**"),
            matcher(HttpMethod.POST, "/api/graphql"));
    private static final String MESSAGE = "Too many requests. Try again in a few seconds.";

    private final RequestCounter counter;
    private final Clock clock;
    private final int writesPerHost;
    private final int bidsPerUser;
    private final int readsPerHost;

    RequestLimitFilter(RequestCounter counter, Clock clock,
            @Value("${app.rate-limit.writes-per-host:10}") int writesPerHost,
            @Value("${app.rate-limit.bids-per-user:10}") int bidsPerUser,
            @Value("${app.rate-limit.reads-per-host:100}") int readsPerHost) {
        this.counter = counter;
        this.clock = clock;
        this.writesPerHost = writesPerHost;
        this.bidsPerUser = bidsPerUser;
        this.readsPerHost = readsPerHost;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String host = ClientAddress.of(request);
        long second = clock.instant().getEpochSecond();
        long minute = second / 60;
        String user = userOf(SecurityContextHolder.getContext().getAuthentication());

        String rejected = null;
        if (WRITES.matches(request)) {
            if (counter.increment("writes:" + host, minute) > writesPerHost) {
                rejected = "writes";
            } else if (BIDS.matches(request) && user != null
                    && counter.increment("bids:" + user, minute) > bidsPerUser) {
                rejected = "bids";
            }
        } else if (READS.matches(request) && counter.increment("reads:" + host, minute) > readsPerHost) {
            rejected = "reads";
        }

        if (rejected == null) {
            chain.doFilter(request, response);
            return;
        }
        long retryAfter = 60 - second % 60;
        request.setAttribute(GROUP_ATTRIBUTE, rejected);
        ApiError error = new ApiError("TOO_MANY_REQUESTS", MESSAGE, Map.of("retryAfterSeconds", retryAfter));
        response.setStatus(429);
        response.setHeader("Retry-After", String.valueOf(retryAfter));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"code\":\"" + error.code() + "\",\"message\":\"" + error.message()
                + "\",\"params\":{\"retryAfterSeconds\":" + retryAfter + "}}");
    }

    private static RequestMatcher matcher(HttpMethod method, String path) {
        return PathPatternRequestMatcher.withDefaults().matcher(method, path);
    }

    private static String userOf(Authentication authentication) {
        return authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken ? null : authentication.getName();
    }
}
