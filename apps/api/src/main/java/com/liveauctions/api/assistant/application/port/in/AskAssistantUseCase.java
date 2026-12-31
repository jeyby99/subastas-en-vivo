package com.liveauctions.api.assistant.application.port.in;

import com.liveauctions.api.assistant.domain.Answer;
import java.util.UUID;

/** Answers a question about the rules of the auctions (GPW-153). */
public interface AskAssistantUseCase {

    /** @param userId who asks. It is only for the limits: the provider never receives it */
    Answer ask(UUID userId, String question);
}
