package com.liveauctions.api.auction.adapter.in.web;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.shared.security.TestKeycloak;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * GPW-146, criteria 2 to 4, in the whole API with the staff routes on. A test key signs the staff token;
 * the account of the other side registers and signs in for real. StaffSecurityTest has every kind of token.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class StaffAuctionsIntegrationTest {

    private static final String STAFF_ROUTE = "/api/admin/auctions";
    private static final TestKeycloak keycloak = new TestKeycloak();

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AuctionRepository auctions;

    private MockMvc mvc;
    private String email;
    private String ourToken;

    @DynamicPropertySource
    static void staffRoutesOn(DynamicPropertyRegistry registry) {
        registry.add("app.staff.issuer", () -> TestKeycloak.ISSUER);
        registry.add("app.staff.jwks-url", keycloak::jwksUrl);
    }

    /** An account with ADMIN in our database, signed in after getting it. */
    @BeforeEach
    void signInAsAnAdminOfOurDatabase() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        email = UUID.randomUUID() + "@test.local";
        String password = UUID.randomUUID().toString();
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                {"displayName": "Eva", "email": "%s", "password": "%s", "city": "Quito"}
                """.formatted(email, password))).andExpect(status().isCreated());
        jdbc.update("insert into user_roles (user_id, role) select id, 'ADMIN' from users where email = ?", email);
        ourToken = JsonPath.read(mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
                        {"email": "%s", "password": "%s"}
                        """.formatted(email, password)))
                .andExpect(jsonPath("$.user.roles[0]").value("ADMIN"))
                .andReturn().getResponse().getContentAsString(), "$.token");
    }

    @Test
    void theStaffReadsTheAuctionsWithTheFieldsOfTheContract() throws Exception {
        UUID seller = jdbc.queryForObject("select id from users where email = ?", UUID.class, email);
        UUID id = auctions.create(seller, new NewAuction("Vintage camera", "Works fine", Category.CAMERAS,
                new BigDecimal("120"), Instant.parse("2099-01-04T15:00:00Z"), null)).id();

        mvc.perform(get(STAFF_ROUTE).header("Authorization", "Bearer " + keycloak.adminToken()))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        [{"id": "%s", "title": "Vintage camera", "status": "OPEN", "outcome": "PENDING",
                          "currentPrice": 120.0, "bidCount": 0, "closesAt": "2099-01-04T15:00:00Z",
                          "sellerName": "Eva", "sellerEmail": "%s", "winnerName": null, "winnerEmail": null,
                          "paymentStatus": null}]
                        """.formatted(id, email)));
        mvc.perform(get(STAFF_ROUTE + "?page=0").header("Authorization", "Bearer " + keycloak.adminToken()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.params.field").value("page"));
    }

    @Test
    void anAccountWithAdminInOurDatabaseDoesNotGetIn() throws Exception {
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + ourToken)).andExpect(status().isOk());
        mvc.perform(get(STAFF_ROUTE).header("Authorization", "Bearer " + ourToken))
                .andExpect(status().isUnauthorized());
    }

    /** GPW-149, criteria 6 and 7: there is no MongoDB here, and only the staff learns that. */
    @Test
    void withoutMongoDbTheAuditTrailAnswers404() throws Exception {
        String route = STAFF_ROUTE + "/" + UUID.randomUUID() + "/audit";
        mvc.perform(get(route).header("Authorization", "Bearer " + keycloak.adminToken()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("The resource does not exist."));
        mvc.perform(get(route).header("Authorization", "Bearer " + ourToken)).andExpect(status().isUnauthorized());
    }

    @Test
    void theStaffCannotPublishBidOrPay() throws Exception {
        for (String path : new String[] {"/api/auctions", "/api/auctions/" + UUID.randomUUID() + "/bids",
                "/api/payments/card-registrations"}) {
            mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{}")
                    .header("Authorization", "Bearer " + keycloak.adminToken())).andExpect(status().isUnauthorized());
        }
    }
}
