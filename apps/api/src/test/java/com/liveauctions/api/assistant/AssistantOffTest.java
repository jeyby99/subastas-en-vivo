package com.liveauctions.api.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.shared.assistant.AssistantWorker;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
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

    /** GPW-152, criterion 4: the real wiring, without the settings of the provider. */
    @Test
    void theSuggestionOfATextAnswers503Too() throws Exception {
        http.perform(post("/api/auctions/suggestion").contentType(MediaType.IMAGE_JPEG)
                        .content(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF})
                        .with(jwt().jwt(token -> token.subject(UUID.randomUUID().toString()))
                                .authorities(new SimpleGrantedAuthority("ROLE_SELLER"))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SUGGESTION_UNAVAILABLE"));
    }

    @Test
    void nothingRunsInTheBackground() {
        assertThat(context.getBeanNamesForType(AssistantWorker.class)).isEmpty();
    }
}
