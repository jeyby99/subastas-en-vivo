package com.liveauctions.api.shared.ratelimit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.InstantSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Writes one line when the bids of a user are rejected again and again (GPW-91), in the format of the
 * security events of GPW-127. The CloudWatch alarm filters by the name of the event: changing it also
 * changes its metric filter. It is a sign to check, not a proof of abuse.
 *
 * <p>It reads the status of the answer, so it counts every {@code 429} on the bid route, whatever limit
 * rejected it: from one computer, the limit of the host always rejects before the one of the user. It runs
 * just before RequestLimitFilter and after Spring Security, so the user is known.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 1)
class BidLimitAlertFilter extends OncePerRequestFilter {

    private static final String EVENT = "BID_LIMIT_REPEATED";
    private static final Logger log = LoggerFactory.getLogger(BidLimitAlertFilter.class);
    private static final RequestMatcher BIDS =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/auctions/{id}/bids");

    private final RepeatedBidLimit limit;

    BidLimitAlertFilter(InstantSource clock) {
        this.limit = new RepeatedBidLimit(clock);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        chain.doFilter(request, response);
        if (response.getStatus() != 429 || !BIDS.matches(request)) {
            return;
        }
        Authentication user = SecurityContextHolder.getContext().getAuthentication();
        if (user instanceof JwtAuthenticationToken && limit.isRepeated(user.getName())) {
            log.atWarn()
                    .addKeyValue("event", EVENT)
                    .addKeyValue("userId", user.getName())
                    .log("Security event {}", EVENT);
        }
    }
}
