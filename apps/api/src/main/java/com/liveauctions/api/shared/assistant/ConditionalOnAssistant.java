package com.liveauctions.api.shared.assistant;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;

/** Only with the vector database, the key and both models. Without one of them the assistant answers 503. */
@Retention(RetentionPolicy.RUNTIME)
@ConditionalOnExpression("!environment.getProperty('app.vector-datasource.url', '').isBlank()"
        + " && !environment.getProperty('app.ai.api-key', '').isBlank()"
        + " && !environment.getProperty('app.ai.model', '').isBlank()"
        + " && !environment.getProperty('app.ai.embedding-model', '').isBlank()")
public @interface ConditionalOnAssistant {
}
