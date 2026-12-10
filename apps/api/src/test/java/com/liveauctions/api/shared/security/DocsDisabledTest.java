package com.liveauctions.api.shared.security;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * GPW-132 with the default configuration, which is the one of PROD (criterion 4): the docs do not
 * exist, with or without any credentials.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DocsDisabledTest {

    private static final String[] DOCS = {"/api/docs", "/api/docs/swagger-ui/index.html", "/api/docs/openapi.json",
            "/api/docs/openapi.json/swagger-config"};

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JwtEncoder jwtEncoder;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/docs", "/api/docs/swagger-ui/index.html", "/api/docs/openapi.json",
            "/api/docs/openapi.json/swagger-config"})
    void theDocsAnswerNotFoundWithoutCredentials(String path) throws Exception {
        mvc.perform(get(path))
                .andExpect(status().isNotFound())
                .andExpect(header().doesNotExist("WWW-Authenticate"))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void theDocsAnswerNotFoundWithBasicCredentialsOrAJwt() throws Exception {
        Instant now = Instant.now();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),
                JwtClaimsSet.builder().issuer("live-auctions-api").subject(UUID.randomUUID().toString())
                        .issuedAt(now).expiresAt(now.plusSeconds(600)).claim("roles", List.of("BUYER")).build()))
                .getTokenValue();

        for (String path : DOCS) {
            mvc.perform(get(path).with(httpBasic(DocsEnabledTest.USER, DocsEnabledTest.PASSWORD)))
                    .andExpect(status().isNotFound());
            mvc.perform(get(path).header("Authorization", "Bearer " + token))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void theApiStillWorks() throws Exception {
        mvc.perform(get("/api/auctions")).andExpect(status().isOk());
    }

    @Test
    void docsTurnedOnWithoutAUserOrPasswordStopTheStart() {
        assertThatThrownBy(() -> DocsSecurityConfiguration.docsLogin("docs", ""))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_DOCS_PASSWORD");
        assertThatThrownBy(() -> DocsSecurityConfiguration.docsLogin(" ", "secret"))
                .isInstanceOf(IllegalStateException.class);
    }
}
