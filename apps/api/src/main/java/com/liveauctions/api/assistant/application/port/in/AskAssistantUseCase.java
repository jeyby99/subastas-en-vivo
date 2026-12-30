package com.liveauctions.api.assistant.application.port.in;

import com.liveauctions.api.assistant.domain.Answer;

/** Answers a question about the rules of the auctions (GPW-153). */
public interface AskAssistantUseCase {

    Answer ask(String question);
}
