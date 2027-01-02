package com.liveauctions.api.shared.assistant;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;

/** Only with the key and the language model: what the suggestion of a text needs (GPW-152). The assistant needs more. */
@Retention(RetentionPolicy.RUNTIME)
@ConditionalOnExpression("!environment.getProperty('app.ai.api-key', '').isBlank()"
        + " && !environment.getProperty('app.ai.model', '').isBlank()")
public @interface ConditionalOnLanguageModel {
}
