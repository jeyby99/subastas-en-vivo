package com.liveauctions.api.auction.adapter.out.cache;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.liveauctions.api.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/** Criterion 7 of GPW-227: the API starts and stays healthy although nobody answers at the address of Valkey. */
@SpringBootTest(properties = {"app.closing.enabled=false", "app.valkey.url=redis://localhost:1"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class StartWithoutValkeyTest {

    @Autowired
    private MockMvc http;

    @Test
    void theApiStartsAndAnswersFromThePrimary() throws Exception {
        http.perform(get("/actuator/health")).andExpect(status().isOk());
        http.perform(get("/api/auctions"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Read-Source", "primary"));
    }
}
