package com.liveauctions.api.assistant.domain;

/** The provider or the vector database is off or did not answer. Nothing else of the API depends on them. */
public class AssistantUnavailableException extends RuntimeException {

    public AssistantUnavailableException(String reason) {
        this(reason, null);
    }

    public AssistantUnavailableException(String reason, Throwable cause) {
        super(reason, cause);
    }
}
