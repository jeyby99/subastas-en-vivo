package com.liveauctions.api.auction.adapter.in.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.hamcrest.Matchers.startsWith;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import org.springframework.security.core.authority.SimpleGrantedAuthority;

/** HTTP tests of the public auction endpoints, against PostgreSQL in Docker. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AuctionControllerTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private AuctionRepository auctions;

    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;
    private Auction auction;
    private UUID seller;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        seller = UUID.randomUUID();
        jdbc.update("""
                insert into users (id, email, password_hash, display_name, city)
                values (?, ?, 'not-a-real-hash', 'Ana Seller', 'Quito')
                """, seller, seller + "@test.local");
        auction = auctions.create(seller, new NewAuction("Vintage camera " + seller, "Good condition",
                Category.CAMERAS, new BigDecimal("120"), Instant.now().plus(2, ChronoUnit.HOURS), null));
    }

    @Test
    void returnsTheAuctionDetailsWithTheContractFields() throws Exception {
        mvc.perform(get("/api/auctions/{id}", auction.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(auction.id().toString()))
                .andExpect(jsonPath("$.sellerName").value("Ana Seller"))
                .andExpect(jsonPath("$.sellerCity").value("Quito"))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.currentPrice").value(120.0))
                .andExpect(jsonPath("$.minimumRaise").value(5.0))
                .andExpect(jsonPath("$.watchers").value(0))
                .andExpect(jsonPath("$.version").value(1));
    }

    @Test
    void listsAuctionsFilteredByText() throws Exception {
        mvc.perform(get("/api/auctions").param("q", auction.title()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(auction.id().toString()));
    }

    @Test
    void answersNotFoundForAnUnknownOrMalformedId() throws Exception {
        mvc.perform(get("/api/auctions/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(get("/api/auctions/not-a-uuid"))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsAnUnknownStatusFilterWithTheFieldName() throws Exception {
        mvc.perform(get("/api/auctions").param("status", "FINISHED"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.params.field").value("status"));
    }

    @Test
    void allowsTheDesktopAppOriginAndRejectsOthers() throws Exception {
        mvc.perform(options("/api/auctions")
                        .header("Origin", "app://web")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "app://web"));
        mvc.perform(options("/api/auctions")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden());
    }

    @Test
    void publishesTheHealthCheckForTheLoadBalancer() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }
    
    @Test
    void publishingWithoutATokenAnswersUnauthorized() throws Exception {
        mvc.perform(post("/api/auctions"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void publishingWithoutTheSellerRoleAnswersForbidden() throws Exception {
        mvc.perform(post("/api/auctions").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_BUYER"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

        private ResultActions publishAsSeller(String title, Instant closesAt) throws Exception {
        return mvc.perform(post("/api/auctions")
                .with(jwt().jwt(token -> token.subject(seller.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_SELLER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"title": "%s", "description": "Works fine", "category": "MUSIC",
                         "startingPrice": 150, "closesAt": "%s"}
                        """.formatted(title, closesAt)));
    }

    @Test
    void publishesAnAuctionForTheSellerInTheToken() throws Exception {
        publishAsSeller("Acoustic guitar " + seller, Instant.now().plus(2, ChronoUnit.HOURS))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", startsWith("/api/auctions/")))
                .andExpect(jsonPath("$.sellerName").value("Ana Seller"))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.currentPrice").value(150.0))
                .andExpect(jsonPath("$.minimumRaise").value(5.0))
                .andExpect(jsonPath("$.version").value(1));
    }

    @Test
    void rejectsAnAuctionThatClosesInLessThanAMinute() throws Exception {
        publishAsSeller("Acoustic guitar", Instant.now().plusSeconds(30))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.params.field").value("closesAt"));
    }
    
}