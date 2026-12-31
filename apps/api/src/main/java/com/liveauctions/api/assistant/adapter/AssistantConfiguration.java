package com.liveauctions.api.assistant.adapter;

import com.liveauctions.api.assistant.application.AnswerQuestionService;
import com.liveauctions.api.assistant.application.DailyLimit;
import com.liveauctions.api.assistant.application.PassageIndex;
import com.liveauctions.api.assistant.application.port.out.Embeddings;
import com.liveauctions.api.assistant.application.port.out.LanguageModel;
import com.liveauctions.api.assistant.application.port.out.Rules;
import com.liveauctions.api.assistant.application.port.out.VectorStore;
import com.liveauctions.api.shared.assistant.ConditionalOnAssistant;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the framework-free assistant into Spring (GPW-153). Without its settings nothing here exists. */
@Configuration
@ConditionalOnAssistant
class AssistantConfiguration {

    @Bean
    DailyLimit dailyLimit(@Value("${app.ai.daily-limit:100}") int perDay,
                          @Value("${app.ai.daily-limit-per-user:20}") int perUser, Clock clock) {
        return new DailyLimit(perDay, perUser, clock);
    }

    @Bean
    AnswerQuestionService answerQuestionService(Rules rules, Embeddings embeddings, VectorStore vectors,
                                                LanguageModel model, DailyLimit limit,
                                                @Value("${app.assistant.maximum-distance}") double maximumDistance) {
        return new AnswerQuestionService(rules, new PassageIndex("rules", embeddings, vectors), embeddings, model,
                limit, maximumDistance);
    }
}
