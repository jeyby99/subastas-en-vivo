package com.liveauctions.api.auction.adapter.out.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.auction.application.port.in.PublishAuctionUseCase;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/** Criterion 4 of GPW-149: the API starts, works and stays healthy although MongoDB is stopped. */
@SpringBootTest(properties = {"app.closing.enabled=false", "app.mongodb.uri=mongodb://localhost:1/live_auctions"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class StartWithoutMongoDbTest {

    @Autowired
    private MockMvc http;

    @Autowired
    private PublishAuctionUseCase publishing;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void theApiPublishesAndStaysHealthyAndTheLogSaysThatTheEventIsLost(CapturedOutput log) throws Exception {
        UUID seller = UUID.randomUUID();
        jdbc.update("""
                insert into users (id, email, password_hash, display_name, city)
                values (?, ?, 'not-a-real-hash', 'Ana Seller', 'Quito')
                """, seller, seller + "@test.local");

        UUID auction = publishing.publish(seller, new NewAuction("Vintage camera", "Good condition", Category.CAMERAS,
                new BigDecimal("120"), Instant.now().plus(2, ChronoUnit.HOURS), null), null).auction().id();

        http.perform(get("/api/auctions/{id}", auction)).andExpect(status().isOk());
        await().atMost(Duration.ofSeconds(10)).until(() -> log.getOut().contains("The audit trail is losing events"));
        http.perform(get("/actuator/health")).andExpect(status().isOk());
        assertThat(log.getOut()).doesNotContain("No server chosen");
    }
}
