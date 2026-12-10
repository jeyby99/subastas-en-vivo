package com.liveauctions.api.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.liveauctions.api.TestcontainersConfiguration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** GPW-132 with the docs on, as in QA and the local stack: criteria 1, 2 and 6. */
@SpringBootTest(properties = {
        "app.docs.enabled=true",
        "app.docs.user=" + DocsEnabledTest.USER,
        "app.docs.password=" + DocsEnabledTest.PASSWORD})
@Import(TestcontainersConfiguration.class)
public class DocsEnabledTest {

    /** Test-only values; real environments read them from APP_DOCS_USER and APP_DOCS_PASSWORD. */
    public static final String USER = "docs-test";
    public static final String PASSWORD = "test-only-docs-password";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private JwtDecoder jwtDecoder;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    /** A real token, signed like the ones of POST /api/auth/login, not a test shortcut. */
    private String buyerToken() {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("live-auctions-api")
                .subject(UUID.randomUUID().toString())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(600))
                .claim("roles", List.of("BUYER"))
                .build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        jwtDecoder.decode(token); // the API itself accepts it
        return token;
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/docs", "/api/docs/swagger-ui/index.html", "/api/docs/openapi.json",
            "/api/docs/openapi.json/swagger-config"})
    void withoutCredentialsItAsksForTheBasicLoginAndShowsNothing(String path) throws Exception {
        String body = mvc.perform(get(path))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", startsWith("Basic ")))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("openapi").doesNotContain("swagger").doesNotContain("/api/auctions");
    }

    @Test
    void aWrongPasswordIsRejected() throws Exception {
        mvc.perform(get("/api/docs/openapi.json").with(httpBasic(USER, "not-the-password")))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", startsWith("Basic ")));
    }

    @Test
    void aValidJwtDoesNotOpenTheDocs() throws Exception {
        String token = buyerToken();

        mvc.perform(get("/api/docs/openapi.json").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", startsWith("Basic ")));
    }

    @Test
    void theDocsLoginDoesNotCallTheApi() throws Exception {
        mvc.perform(post("/api/auctions").with(httpBasic(USER, PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"));
    }

    @Test
    void theDocsUrlOpensSwaggerUi() throws Exception {
        mvc.perform(get("/api/docs").with(httpBasic(USER, PASSWORD)))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/api/docs/swagger-ui/index.html"));
        mvc.perform(get("/api/docs/swagger-ui/index.html").with(httpBasic(USER, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("swagger-ui")));
        mvc.perform(get("/api/docs/openapi.json/swagger-config").with(httpBasic(USER, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("/api/docs/openapi.json"));
    }

    @Test
    void theDocumentDeclaresTheBearerSchemeAndOnlyTheApi() throws Exception {
        mvc.perform(get("/api/docs/openapi.json").with(httpBasic(USER, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("Live Auctions API"))
                .andExpect(jsonPath("$.servers[0].url").value("/"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.type").value("http"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.bearerFormat").value("JWT"))
                .andExpect(jsonPath("$.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/actuator/health']").doesNotExist())
                .andExpect(jsonPath("$.paths['/error']").doesNotExist());
    }
}
