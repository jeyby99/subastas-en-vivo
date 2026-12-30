package com.liveauctions.api.shared.mongodb;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;

/** Only with APP_MONGODB_URI. The property always exists, so an empty one must also count as absent. */
@Retention(RetentionPolicy.RUNTIME)
@ConditionalOnExpression("!environment.getProperty('app.mongodb.uri', '').isBlank()")
public @interface ConditionalOnMongoDb {
}
