package com.liveauctions.api.shared.security;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * GPW-200: the load balancer takes an instance out when its database fails, and not when a part it can
 * work without (the cache, the read replica) does. The parts are switches, so no database is needed;
 * AuctionControllerTest reads the same address with the real one.
 */
@SpringBootTest(classes = LoadBalancerHealthTest.HealthOnly.class)
class LoadBalancerHealthTest {

    private static final AtomicBoolean DATABASE_UP = new AtomicBoolean();
    private static final AtomicBoolean CACHE_UP = new AtomicBoolean();

    /** A key made for this run: these requests carry no token. */
    @DynamicPropertySource
    static void jwtKey(DynamicPropertyRegistry registry) {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        registry.add("app.jwt.secret", () -> Base64.getEncoder().encodeToString(key));
    }

    @Autowired
    private WebApplicationContext context;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        DATABASE_UP.set(true);
        CACHE_UP.set(true);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void answersWithoutATokenAndWithoutDetails() throws Exception {
        mvc.perform(get("/actuator/health/lb"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    void keepsTheInstanceWhenOnlyTheCacheIsDown() throws Exception {
        CACHE_UP.set(false);

        mvc.perform(get("/actuator/health")).andExpect(status().isServiceUnavailable());
        mvc.perform(get("/actuator/health/lb")).andExpect(status().isOk());
    }

    @Test
    void takesTheInstanceOutWhenTheDatabaseIsDown() throws Exception {
        DATABASE_UP.set(false);

        mvc.perform(get("/actuator/health/lb")).andExpect(status().isServiceUnavailable());
    }

    @Test
    void publishesOnlyThatGroup() throws Exception {
        mvc.perform(get("/actuator/health/db")).andExpect(status().isUnauthorized());
    }

    @Configuration
    @EnableAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
    @Import(SecurityConfiguration.class)
    static class HealthOnly {

        @Bean
        HealthIndicator dbHealthIndicator() {
            return () -> DATABASE_UP.get() ? Health.up().build() : Health.down().build();
        }

        @Bean
        HealthIndicator cacheHealthIndicator() {
            return () -> CACHE_UP.get() ? Health.up().build() : Health.down().build();
        }
    }
}
