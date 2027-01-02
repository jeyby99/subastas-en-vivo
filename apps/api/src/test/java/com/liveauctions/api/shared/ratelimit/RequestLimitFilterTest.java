package com.liveauctions.api.shared.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/** GPW-226, criteria 1 to 4, with the limits of the spec and a clock the test moves by hand. */
class RequestLimitFilterTest {

    private Instant now = Instant.parse("2026-12-28T15:00:05Z");

    private final Clock clock = new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    };

    private final RequestLimitFilter filter = new RequestLimitFilter(new InMemoryRequestCounter(), clock, 10, 10, 100);
    private MockHttpServletRequest lastRequest;

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    private MockHttpServletResponse send(String method, String path, String host) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        lastRequest = request;
        request.setRemoteAddr(host);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        if (response.getStatus() == 429) {
            assertThat(chain.getRequest()).as("a rejected request never reaches the API").isNull();
        }
        return response;
    }

    private void signIn(String user) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()));
    }

    /** GPW-153, criterion 6: one person cannot use the limit of the day of the assistant in a few seconds. */
    @Test
    void theOperationsOfTheAssistantShareTheWritesOfTheHost() throws Exception {
        for (int i = 0; i < 5; i++) {
            assertThat(send("POST", "/api/assistant/auction-search", "203.0.113.7").getStatus()).isEqualTo(200);
            assertThat(send("POST", "/api/assistant/questions", "203.0.113.7").getStatus()).isEqualTo(200);
        }

        assertThat(send("POST", "/api/assistant/questions", "203.0.113.7").getStatus()).isEqualTo(429);
        assertThat(send("POST", "/api/assistant/auction-search", "203.0.113.7").getStatus()).isEqualTo(429);
    }

    @Test
    void theEleventhWriteOfAHostInOneMinuteGets429WithRetryAfter() throws Exception {
        for (int i = 0; i < 4; i++) {
            assertThat(send("POST", "/api/auth/login", "203.0.113.7").getStatus()).isEqualTo(200);
        }
        for (int i = 0; i < 3; i++) {
            assertThat(send("POST", "/api/auth/register", "203.0.113.7").getStatus()).isEqualTo(200);
            assertThat(send("POST", "/api/auctions", "203.0.113.7").getStatus()).isEqualTo(200);
        }

        MockHttpServletResponse rejected = send("POST", "/api/auth/login", "203.0.113.7");

        assertThat(rejected.getStatus()).isEqualTo(429);
        assertThat(rejected.getHeader("Retry-After")).isEqualTo("55");
        assertThat(rejected.getContentAsString()).isEqualTo("{\"code\":\"TOO_MANY_REQUESTS\",\"message\":"
                + "\"Too many requests. Try again in a few seconds.\",\"params\":{\"retryAfterSeconds\":55}}");
    }

    @Test
    void anotherHostIsNotAffectedAndTheFirstOneIsServedInTheNextMinute() throws Exception {
        for (int i = 0; i < 11; i++) {
            send("POST", "/api/auctions", "203.0.113.7");
        }
        assertThat(send("POST", "/api/auctions", "203.0.113.7").getStatus()).isEqualTo(429);

        assertThat(send("POST", "/api/auctions", "198.51.100.2").getStatus()).isEqualTo(200);
        now = Instant.parse("2026-12-28T15:01:00Z");
        assertThat(send("POST", "/api/auctions", "203.0.113.7").getStatus()).isEqualTo(200);
    }

    @Test
    void aUserPlacesAtMostTenBidsAMinuteFromAnyHost() throws Exception {
        signIn("buyer-1");
        for (int i = 0; i < 10; i++) {
            String host = i % 2 == 0 ? "203.0.113.7" : "198.51.100.2";
            assertThat(send("POST", "/api/auctions/a1/bids", host).getStatus()).isEqualTo(200);
        }

        assertThat(send("POST", "/api/auctions/a1/bids", "192.0.2.9").getStatus()).isEqualTo(429);
        assertThat(lastRequest.getAttribute(RequestLimitFilter.GROUP_ATTRIBUTE)).isEqualTo("bids");
    }

    @Test
    void theHundredAndFirstReadGets429AndTheWebhookIsNeverLimited() throws Exception {
        for (int i = 0; i < 100; i++) {
            assertThat(send("GET", "/api/auctions/a1/bids", "203.0.113.7").getStatus()).isEqualTo(200);
        }
        assertThat(send("GET", "/api/auctions", "203.0.113.7").getStatus()).isEqualTo(429);
        assertThat(lastRequest.getAttribute(RequestLimitFilter.GROUP_ATTRIBUTE)).isEqualTo("reads");

        for (int i = 0; i < 20; i++) {
            assertThat(send("POST", "/api/webhooks/stripe", "203.0.113.7").getStatus()).isEqualTo(200);
            assertThat(send("GET", "/actuator/health", "203.0.113.7").getStatus()).isEqualTo(200);
            assertThat(send("OPTIONS", "/api/auctions", "203.0.113.7").getStatus()).isEqualTo(200);
        }
    }

    /** GPW-158: a SOAP request is always a POST, but it only reads. */
    @Test
    void soapAndRestShareTheLimitOfReads() throws Exception {
        for (int i = 0; i < 50; i++) {
            assertThat(send("GET", "/api/auctions", "203.0.113.7").getStatus()).isEqualTo(200);
            assertThat(send("POST", "/api/soap", "203.0.113.7").getStatus()).isEqualTo(200);
        }

        assertThat(send("POST", "/api/soap", "203.0.113.7").getStatus()).isEqualTo(429);
        assertThat(lastRequest.getAttribute(RequestLimitFilter.GROUP_ATTRIBUTE)).isEqualTo("reads");
        assertThat(send("GET", "/api/auctions", "203.0.113.7").getStatus()).isEqualTo(429);
    }

    /** GPW-156, criterion 10: GraphQL is always a POST, but it is a read, also with another way to write its path. */
    @Test
    void graphQlSharesTheReadsOfRestAndNotTheWrites() throws Exception {
        for (int i = 0; i < 50; i++) {
            assertThat(send("POST", "/api/graphql", "203.0.113.7").getStatus()).isEqualTo(200);
            assertThat(send("GET", "/api/auctions", "203.0.113.7").getStatus()).isEqualTo(200);
        }

        assertThat(send("POST", "/api/%67raphql", "203.0.113.7").getStatus()).isEqualTo(429);
        assertThat(lastRequest.getAttribute(RequestLimitFilter.GROUP_ATTRIBUTE)).isEqualTo("reads");
        assertThat(send("GET", "/api/auctions", "203.0.113.7").getStatus()).isEqualTo(429);
        assertThat(send("POST", "/api/auth/login", "203.0.113.7").getStatus()).isEqualTo(200);
    }

    /** Spring decodes the path before it chooses the controller, so every spelling is the same request. */
    @Test
    void aPathWrittenInAnotherWayIsCountedToo() throws Exception {
        for (int i = 0; i < 10; i++) {
            assertThat(send("POST", "/api/auth/%6Cogin", "203.0.113.7").getStatus()).isEqualTo(200);
        }
        assertThat(send("POST", "/api/auth/%6Cogin", "203.0.113.7").getStatus()).isEqualTo(429);
        assertThat(send("POST", "/api/auth/login", "203.0.113.7").getStatus()).isEqualTo(429);

        for (int i = 0; i < 100; i++) {
            assertThat(send(i % 2 == 0 ? "GET" : "HEAD", "/%61pi/auctions", "203.0.113.7").getStatus()).isEqualTo(200);
        }
        assertThat(send("GET", "/%61pi/auctions", "203.0.113.7").getStatus()).isEqualTo(429);
        assertThat(send("HEAD", "/api/auctions", "203.0.113.7").getStatus()).isEqualTo(429);
    }

    @Test
    void aUserCannotPassTheBidLimitWithAnotherSpellingOfThePath() throws Exception {
        signIn("buyer-1");
        for (int i = 0; i < 10; i++) {
            assertThat(send("POST", "/api/auctions/a1/%62ids", "203.0.113." + i).getStatus()).isEqualTo(200);
        }

        assertThat(send("POST", "/api/auctions/a1/bids", "192.0.2.9").getStatus()).isEqualTo(429);
        assertThat(lastRequest.getAttribute(RequestLimitFilter.GROUP_ATTRIBUTE)).isEqualTo("bids");
    }

    /** An endpoint that checks cards attracts abuse (GPW-237), so it shares the writes of the host. */
    @Test
    void theRegistrationOfACardCountsAsAWrite() throws Exception {
        for (int i = 0; i < 10; i++) {
            assertThat(send("POST", "/api/payments/card-registrations", "203.0.113.7").getStatus()).isEqualTo(200);
        }

        assertThat(send("POST", "/api/payments/card-registrations", "203.0.113.7").getStatus()).isEqualTo(429);
    }

    /** It uses the limit of the day of everybody, like the assistant (GPW-152). */
    @Test
    void theSuggestionOfATextCountsAsAWrite() throws Exception {
        for (int i = 0; i < 10; i++) {
            assertThat(send("POST", "/api/auctions/suggestion", "203.0.113.7").getStatus()).isEqualTo(200);
        }

        assertThat(send("POST", "/api/auctions/suggestion", "203.0.113.7").getStatus()).isEqualTo(429);
    }

    @Test
    void theCountersOfAPastMinuteAreDropped() {
        InMemoryRequestCounter counter = new InMemoryRequestCounter();
        counter.increment("writes:203.0.113.7", 1);
        counter.increment("writes:198.51.100.2", 1);

        assertThat(counter.increment("writes:203.0.113.7", 2)).isEqualTo(1);
        assertThat(counter.size()).isEqualTo(1);
    }
}
