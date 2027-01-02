package com.liveauctions.api.shared.monitoring;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.filter.ServerHttpObservationFilter;

/**
 * Gives the SOAP requests a route in the request meter (GPW-158). Only the controllers of Spring MVC name
 * theirs, so without it HttpRequestMeter could not tell these requests from the others.
 *
 * <p>It also answers 404 when the path is not written as it is: {@code /api/%73oap} and {@code /api/soap;a=b} reach
 * the SOAP servlet too, but Spring Security fails with them: a 500 with an error in the log, that can count as a
 * failure of the API. So it runs after the filter that measures the requests and before Spring Security.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class SoapRoute extends OncePerRequestFilter {

    static final String PATH = "/api/soap";

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getServletPath().equals(PATH); // decoded, unlike getRequestURI
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String asItArrived = request.getRequestURI();
        if (!asItArrived.equals(PATH) && !asItArrived.startsWith(PATH + "/")) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        ServerHttpObservationFilter.findObservationContext(request)
                .ifPresent(context -> context.setPathPattern(PATH));
        chain.doFilter(request, response);
    }
}
