package com.liveauctions.api.assistant.adapter;

import com.liveauctions.api.assistant.application.DailyLimit;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The one count of the day for everything that uses the provider. It is apart from the assistant because a suggestion
 * (GPW-152) needs the key and a model, but not the vector database.
 */
@Configuration
class DailyLimitConfiguration {

    @Bean
    DailyLimit dailyLimit(@Value("${app.ai.daily-limit:100}") int perDay,
                          @Value("${app.ai.daily-limit-per-user:20}") int perUser, Clock clock) {
        return new DailyLimit(perDay, perUser, clock);
    }
}
