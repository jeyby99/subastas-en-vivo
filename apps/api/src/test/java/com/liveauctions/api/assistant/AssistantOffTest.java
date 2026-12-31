package com.liveauctions.api.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.shared.assistant.AssistantWorker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** GPW-153, criterion 7: without its settings, as in QA and PROD, the assistant answers 503 and does nothing else. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@AutoConfigureMockMvc
class AssistantOffTest {

    @Autowired
    private MockMvc http;

    @Autowired
    private ApplicationContext context;

    @ParameterizedTest
    @ValueSource(strings = {"/api/assistant/auction-search", "/api/assistant/questions"})
    void bothOperationsAnswer503(String path) throws Exception {
        http.perform(post(path).with(jwt()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"bici\",\"question\":\"¿Quién gana?\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("ASSISTANT_UNAVAILABLE"));
    }

    @Test
    void nothingRunsInTheBackground() {
        assertThat(context.getBeanNamesForType(AssistantWorker.class)).isEmpty();
    }
}
