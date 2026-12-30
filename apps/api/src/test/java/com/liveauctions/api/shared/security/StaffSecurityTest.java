package com.liveauctions.api.shared.security;

import static com.liveauctions.api.shared.security.TestKeycloak.claims;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * GPW-146, criteria 3, 4 and 5: who opens the door of the staff routes. Only the security chains and one
 * route on each side, so it needs no database and no Keycloak: a test key signs the tokens.
 */
class StaffSecurityTest {

    private static final String STAFF_ROUTE = "/api/admin/probe";
    private static final String CLIENT_IP = "198.51.100.77";
    private static final byte[] OUR_KEY = UUID.randomUUID().toString().getBytes();
    private static final TestKeycloak keycloak = new TestKeycloak();

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @RestController
    static class OneRouteOnEachSide {
        @GetMapping(STAFF_ROUTE)
        String staff() {
            return "staff";
        }

        @GetMapping("/api/probe")
        String user() {
            return "user";
        }
    }

    private final WebApplicationContextRunner api = new WebApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(SecurityConfiguration.class, StaffSecurityConfiguration.class,
                    OneRouteOnEachSide.class)
            .withPropertyValues("app.jwt.secret=" + Base64.getEncoder().encodeToString(OUR_KEY));
    private final WebApplicationContextRunner apiWithStaff = api.withPropertyValues(
            "app.staff.issuer=" + TestKeycloak.ISSUER, "app.staff.jwks-url=" + keycloak.jwksUrl());

    private final Logger logger = (Logger) LoggerFactory.getLogger(SecurityEventLog.class);
    private final ListAppender<ILoggingEvent> events = new ListAppender<>();
    private final Logger staffLogger = (Logger) LoggerFactory.getLogger(StaffSecurityConfiguration.class);
    private final ListAppender<ILoggingEvent> problems = new ListAppender<>();

    @BeforeEach
    void collectTheSecurityLog() {
        events.start();
        logger.addAppender(events);
        problems.start();
        staffLogger.addAppender(problems);
    }

    @AfterEach
    void stopCollecting() {
        logger.detachAppender(events);
        staffLogger.detachAppender(problems);
    }

    @Test
    void aStaffMemberWithAdminGetsIn() {
        call(apiWithStaff, keycloak.adminToken(), get(STAFF_ROUTE), 200, "staff");

        assertThat(events.list).isEmpty();
    }

    /** Each one is the token that gets in, with one thing changed. */
    static Stream<Arguments> tokensThatAreNotOfOurStaff() throws Exception {
        Date anHourAgo = Date.from(Instant.now().minusSeconds(3600));
        return Stream.of(
                arguments("no token", null),
                arguments("text that is not a token", "not-a-token"),
                arguments("expired", staff(claims().expirationTime(anHourAgo))),
                arguments("never expires", staff(claims().expirationTime(null))),
                arguments("another realm", staff(claims().issuer("http://localhost:8180/realms/master"))),
                arguments("another client", staff(claims().audience("another-api"))),
                arguments("no audience", staff(claims().audience((String) null))),
                arguments("another signing key", TestKeycloak.sign(claims(), TestKeycloak.newKey())),
                arguments("no signature", new PlainJWT(claims().build()).serialize()),
                arguments("HS256 with the public key as the secret",
                        hs256(claims(), keycloak.key.toRSAPublicKey().getEncoded())),
                arguments("our own JWT with ADMIN", ourJwt("ADMIN")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("tokensThatAreNotOfOurStaff")
    void anyOtherTokenAnswers401AndLeavesOneLine(String kind, String token) {
        call(apiWithStaff, token, get(STAFF_ROUTE), 401, "UNAUTHORIZED");

        assertOneDeniedLine(401, token);
    }

    static Stream<Arguments> claimsWithoutTheRole() {
        return Stream.of(
                arguments("another role", "realm_access", Map.of("roles", List.of("SUPPORT"))),
                arguments("no roles", "realm_access", null),
                arguments("roles with another shape", "realm_access", "ADMIN"),
                arguments("ADMIN of one client", "resource_access",
                        Map.of("live-auctions-api", Map.of("roles", List.of("ADMIN")))),
                arguments("ADMIN where our JWT has it", "roles", List.of("ADMIN")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("claimsWithoutTheRole")
    void anAccountWithoutAdminAnswers403AndLeavesOneLine(String kind, String claim, Object value) {
        String token = staff(claims().claim("realm_access", null).claim(claim, value));

        call(apiWithStaff, token, get(STAFF_ROUTE), 403, "FORBIDDEN");

        assertOneDeniedLine(403, token);
    }

    @Test
    void aStaffTokenDoesNotOpenTheRoutesOfBuyersAndSellers() {
        for (var request : List.of(get("/api/probe"), post("/api/auctions"), post("/api/auctions/1/bids"))) {
            call(apiWithStaff, keycloak.adminToken(), request, 401, "UNAUTHORIZED");
        }

        assertThat(events.list).as("a 401 of these routes is not logged, as before").isEmpty();
    }

    @Test
    void anotherWayToWriteThePathDoesNotAvoidTheDoor() throws Exception {
        call(apiWithStaff, ourJwt("ADMIN"), get(URI.create("/api/%61dmin/probe")), 401, "UNAUTHORIZED");

        assertThat(events.list).hasSize(1);
    }

    @Test
    void withoutAnIssuerTheStaffRoutesDoNotExist() throws Exception {
        for (String token : new String[] {null, keycloak.adminToken(), ourJwt("ADMIN")}) {
            call(api, token, get(STAFF_ROUTE), 404, "NOT_FOUND");
        }
        call(api, ourJwt("BUYER"), get("/api/probe"), 200, "user");

        assertThat(events.list).isEmpty();
    }

    @Test
    void theApiStartsWithoutKeycloakAndOnlyTheStaffRoutesAnswer503() throws Exception {
        var apiWithoutKeycloak = apiWithStaff.withPropertyValues("app.staff.jwks-url=http://localhost:1/certs");

        call(apiWithoutKeycloak, ourJwt("BUYER"), get("/api/probe"), 200, "user");
        call(apiWithoutKeycloak, null, get(STAFF_ROUTE), 401, "UNAUTHORIZED");
        events.list.clear();

        String token = keycloak.adminToken();
        call(apiWithoutKeycloak, token, get(STAFF_ROUTE), 503, "\"code\":\"STAFF_SIGN_IN_UNAVAILABLE\"");

        assertThat(events.list).as("the token may be right, so it is not a denied access").isEmpty();
        assertThat(problems.list).singleElement().satisfies(line -> assertThat(line.getFormattedMessage())
                .contains("Keycloak").doesNotContain(token, TestKeycloak.EMAIL, CLIENT_IP));
    }

    @Test
    void anIssuerWithoutTheAddressOfItsKeysStopsTheStart() {
        api.withPropertyValues("app.staff.issuer=" + TestKeycloak.ISSUER).run(context -> assertThat(context)
                .hasFailed().getFailure().rootCause().hasMessageContaining("APP_STAFF_JWKS_URL"));
    }

    private static void call(WebApplicationContextRunner api, String token, MockHttpServletRequestBuilder request,
                             int status, String body) {
        request.remoteAddress(CLIENT_IP);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        api.run(context -> MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build()
                .perform(request)
                .andExpect(status().is(status))
                .andExpect(content().string(containsString(body)))
                .andExpect(status == 401 ? header().string("WWW-Authenticate", "Bearer")
                        : header().doesNotExist("WWW-Authenticate")));
    }

    private static String staff(JWTClaimsSet.Builder claims) {
        return TestKeycloak.sign(claims, keycloak.key);
    }

    /** Like the JWT of POST /api/auth/login, for an account with this role in our database. */
    private static String ourJwt(String role) throws JOSEException {
        return hs256(new JWTClaimsSet.Builder().subject(UUID.randomUUID().toString())
                .expirationTime(Date.from(Instant.now().plusSeconds(600))).claim("roles", List.of(role)), OUR_KEY);
    }

    private static String hs256(JWTClaimsSet.Builder claims, byte[] secret) throws JOSEException {
        SignedJWT token = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims.build());
        token.sign(new MACSigner(secret));
        return token.serialize();
    }

    private void assertOneDeniedLine(int status, String token) {
        assertThat(events.list).singleElement().satisfies(event -> assertThat(
                event.getFormattedMessage() + event.getKeyValuePairs() + event.getMDCPropertyMap())
                .contains("event=\"ACCESS_DENIED\"", "status=\"" + status + "\"", "path=\"" + STAFF_ROUTE + "\"")
                .doesNotContain(TestKeycloak.EMAIL, CLIENT_IP, token == null ? "Bearer" : token));
    }
}
