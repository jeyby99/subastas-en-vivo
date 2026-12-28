package com.liveauctions.api.auction.adapter.in.web;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** HTTP tests of the bid endpoints, against PostgreSQL in Docker. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class BidControllerTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private AuctionRepository auctions;

    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;
    private Auction auction;
    private UUID seller;
    private UUID buyer;

    private UUID createUser(String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into users (id, email, password_hash, display_name, city)
                values (?, ?, 'not-a-real-hash', ?, 'Quito')
                """, id, id + "@test.local", name);
        return id;
    }

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        seller = createUser("Ana Seller");
        buyer = createUser("Luis Buyer");
        auction = auctions.create(seller, new NewAuction("Vintage camera", "Good condition",
                Category.CAMERAS, new BigDecimal("120"), Instant.now().plus(2, ChronoUnit.HOURS), null));
    }

    private ResultActions bid(UUID user, String role, String key, String amount) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/auctions/{id}/bids", auction.id())
                .with(jwt().jwt(token -> token.subject(user.toString()))
                        .authorities(new SimpleGrantedAuthority(role)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\": " + amount + "}");
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return mvc.perform(request);
    }

    @Test
    void acceptsABidWith201AndAnswersARetryWith200AndTheSameBid() throws Exception {
        String body = bid(buyer, "ROLE_BUYER", "key-1", "120")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.amount").value(120.0))
                .andExpect(jsonPath("$.bidderName").value("Luis Buyer"))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");

        bid(buyer, "ROLE_BUYER", "key-1", "120")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id));

        mvc.perform(get("/api/auctions/{id}/bids", auction.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void needsATokenAndTheBuyerRole() throws Exception {
        mvc.perform(post("/api/auctions/{id}/bids", auction.id())
                        .header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 120}"))
                .andExpect(status().isUnauthorized());

        bid(buyer, "ROLE_SELLER", "key-1", "120")
                .andExpect(status().isForbidden());
    }

    @Test
    void theSellerCannotBidOnTheirOwnAuction() throws Exception {
        bid(seller, "ROLE_BUYER", "key-1", "120")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SELLER_CANNOT_BID"));
    }

    @Test
    void aLowBidTellsTheMinimum() throws Exception {
        bid(buyer, "ROLE_BUYER", "key-1", "100")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BID_TOO_LOW"))
                .andExpect(jsonPath("$.params.minimum").value(120.0));
    }

    @Test
    void anAmountThatCouldNeverBeChargedIsAValidationError() throws Exception {
        for (String amount : new String[] {"1000000", "10000000000", "1e10000000"}) {
            bid(buyer, "ROLE_BUYER", "key-1", amount)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.params.field").value("amount"));
        }
    }

    @Test
    void aMissingIdempotencyKeyIsAValidationError() throws Exception {
        bid(buyer, "ROLE_BUYER", null, "120")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.params.field").value("idempotencyKey"));
    }

    @Test
    void theHistoryOfAnUnknownAuctionIsNotFound() throws Exception {
        mvc.perform(get("/api/auctions/{id}/bids", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
}