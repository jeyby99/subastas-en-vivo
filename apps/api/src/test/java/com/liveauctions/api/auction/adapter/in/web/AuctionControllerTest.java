package com.liveauctions.api.auction.adapter.in.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.auction.application.port.in.CloseAuctionUseCase;
import com.liveauctions.api.auction.application.port.in.PlaceBidUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.auction.domain.NewBid;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.MvcResult;
import java.util.concurrent.Future;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Callable;
import java.util.List;
import java.util.ArrayList;
import com.jayway.jsonpath.JsonPath;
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
import static org.assertj.core.api.Assertions.assertThat;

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

    @Autowired
    private PlaceBidUseCase bidding;

    @Autowired
    private CloseAuctionUseCase closing;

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
    void anOpenAuctionHasAPendingOutcomeAndNoWinnerYet() throws Exception {
        mvc.perform(get("/api/auctions/{id}", auction.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("PENDING"))
                .andExpect(jsonPath("$.winner").doesNotExist())
                .andExpect(jsonPath("$.finalPrice").doesNotExist());
    }

    @Test
    void aClosedAuctionShowsItsWinnerAndFinalPriceButNeverTheWinnersEmail() throws Exception {
        UUID buyer = UUID.randomUUID();
        jdbc.update("""
                insert into users (id, email, password_hash, display_name, city)
                values (?, ?, 'not-a-real-hash', 'Luis Buyer', 'Quito')
                """, buyer, buyer + "@test.local");
        bidding.place(auction.id(), buyer, new NewBid(new BigDecimal("135"), "key-1"));
        jdbc.update("update auctions set closes_at = now() - interval '1 second' where id = ?", auction.id());
        closing.closeDueAuctions();

        String body = mvc.perform(get("/api/auctions/{id}", auction.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.outcome").value("PENDING"))
                .andExpect(jsonPath("$.winner.id").value(buyer.toString()))
                .andExpect(jsonPath("$.winner.displayName").value("Luis Buyer"))
                .andExpect(jsonPath("$.finalPrice").value(135.0))
                .andExpect(jsonPath("$.winnerBidId").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("@test.local").doesNotContain("email");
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
        for (String path : new String[] {"/actuator/health", "/actuator/health/lb"}) {
            mvc.perform(get(path))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("UP"));
        }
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
        return publishAsSeller(title, closesAt, null);
    }

    private ResultActions publishAsSeller(String title, Instant closesAt, String idempotencyKey) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/auctions");
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return mvc.perform(request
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

    /** GPW-229, criteria 1 and 3: one key publishes once, even when both requests arrive together. */
    @Test
    void twoSimultaneousPublishesWithOneKeyCreateOneAuction() throws Exception {
        String title = "Acoustic guitar " + seller;
        Instant closesAt = Instant.now().plus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<MvcResult> publish = () -> publishAsSeller(title, closesAt, "publish-1").andReturn();
            List<Future<MvcResult>> answers = pool.invokeAll(List.of(publish, publish));
            List<Integer> statuses = new ArrayList<>();
            List<String> ids = new ArrayList<>();
            for (Future<MvcResult> answer : answers) {
                statuses.add(answer.get().getResponse().getStatus());
                ids.add(JsonPath.read(answer.get().getResponse().getContentAsString(), "$.id"));
            }

            assertThat(statuses).containsExactlyInAnyOrder(201, 200);
            assertThat(ids.get(0)).isEqualTo(ids.get(1));
        } finally {
            pool.shutdown();
        }
        assertThat(jdbc.queryForObject("select count(*) from items where seller_id = ? and idempotency_key = ?",
                Integer.class, seller, "publish-1")).isEqualTo(1);

        publishAsSeller("Electric guitar " + seller, closesAt, "publish-1")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        assertThat(jdbc.queryForObject("select count(*) from items where seller_id = ?", Integer.class, seller))
                .isEqualTo(2);
    }

    /** GPW-229: with one key and different data at the same time, one request publishes and the other gets 409. */
    @Test
    void twoSimultaneousPublishesWithOneKeyAndOtherDataPublishOnce() throws Exception {
        Instant closesAt = Instant.now().plus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Callable<MvcResult>> publishes = List.of(
                    () -> publishAsSeller("Acoustic guitar " + seller, closesAt, "publish-2").andReturn(),
                    () -> publishAsSeller("Electric guitar " + seller, closesAt, "publish-2").andReturn());
            List<Integer> statuses = new ArrayList<>();
            for (Future<MvcResult> answer : pool.invokeAll(publishes)) {
                statuses.add(answer.get().getResponse().getStatus());
            }

            assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        } finally {
            pool.shutdown();
        }
        assertThat(jdbc.queryForObject("select count(*) from items where seller_id = ? and idempotency_key = ?",
                Integer.class, seller, "publish-2")).isEqualTo(1);
    }

    /** GPW-229, criterion 4: the apps already installed send no key and still publish. */
    @Test
    void publishingWithoutAKeyWorksAsBefore() throws Exception {
        Instant closesAt = Instant.now().plus(2, ChronoUnit.HOURS);
        publishAsSeller("Acoustic guitar " + seller, closesAt).andExpect(status().isCreated());
        publishAsSeller("Acoustic guitar " + seller, closesAt).andExpect(status().isCreated());
    }

    @Test
    void rejectsAnAuctionThatClosesInLessThanAMinute() throws Exception {
        publishAsSeller("Acoustic guitar", Instant.now().plusSeconds(30))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.params.field").value("closesAt"));
    }
    
}