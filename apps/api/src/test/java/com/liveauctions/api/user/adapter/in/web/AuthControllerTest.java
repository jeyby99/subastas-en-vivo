package com.liveauctions.api.user.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.liveauctions.api.TestcontainersConfiguration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** Sign-up, sign-in and /me through HTTP, with real BCrypt, real JWTs and PostgreSQL in Docker. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AuthControllerTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;
    private String email;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        email = "ana-" + UUID.randomUUID() + "@test.local";
    }

    private ResultActions register(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                {"displayName": "Ana", "email": "%s", "password": "%s", "city": "Quito"}
                """.formatted(email, password)));
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
                {"email": "%s", "password": "%s"}
                """.formatted(email, password)));
    }

    @Test
    void registersAndUsesTheTokenToReadTheCurrentUser() throws Exception {
        String body = register(email, "secret-123")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.email").value(email))
                .andExpect(jsonPath("$.user.roles[0]").value("BUYER"))
                .andExpect(jsonPath("$.user.roles[1]").value("SELLER"))
                .andExpect(jsonPath("$.user.cardVerified").value(false))
                .andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(body, "$.token");

        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void storesABcryptHashAndNeverThePassword() throws Exception {
        register(email, "secret-123").andExpect(status().isCreated());

        String hash = jdbc.queryForObject("select password_hash from users where email = ?", String.class, email);

        assertThat(hash).startsWith("$2a$10$").doesNotContain("secret-123");
    }

    @Test
    void signsInWithTheRightPasswordOnly() throws Exception {
        register(email, "secret-123").andExpect(status().isCreated());

        login(email.toUpperCase(), "secret-123")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty());
        login(email, "wrong-password")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void rejectsAnEmailThatIsAlreadyRegistered() throws Exception {
        register(email, "secret-123").andExpect(status().isCreated());

        register(email, "other-secret")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_TAKEN"));
    }

    @Test
    void namesTheInvalidFieldOfARegistration() throws Exception {
        register(email, "short")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.params.field").value("password"));
    }

    @Test
    void answersTooManyAttemptsAfterFiveWrongPasswords() throws Exception {
        register(email, "secret-123").andExpect(status().isCreated());
        for (int i = 0; i < 5; i++) {
            login(email, "wrong-password").andExpect(status().isUnauthorized());
        }

        login(email, "secret-123")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS"));
    }
}