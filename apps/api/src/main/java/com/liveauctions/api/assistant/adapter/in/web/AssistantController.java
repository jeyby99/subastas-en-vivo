package com.liveauctions.api.assistant.adapter.in.web;

import com.liveauctions.api.assistant.application.port.in.AskAssistantUseCase;
import com.liveauctions.api.assistant.domain.Answer;
import com.liveauctions.api.assistant.domain.AssistantUnavailableException;
import com.liveauctions.api.assistant.domain.Passage;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Questions about the rules of the auctions (GPW-153). */
@RestController
class AssistantController {

    record QuestionRequest(String question) {
    }

    record AnswerResponse(boolean answered, String answer, List<Source> sources) {

        static AnswerResponse from(Answer answer) {
            return new AnswerResponse(answer.answered(), answer.text(),
                    answer.sources().stream().map(Source::from).toList());
        }
    }

    record Source(String rule, String title) {

        static Source from(Passage passage) {
            return new Source(passage.id(), passage.title());
        }
    }

    /** Empty without the settings of the assistant. */
    private final Optional<AskAssistantUseCase> assistant;

    AssistantController(Optional<AskAssistantUseCase> assistant) {
        this.assistant = assistant;
    }

    @PostMapping("/api/assistant/questions")
    AnswerResponse ask(@AuthenticationPrincipal Jwt jwt, @RequestBody QuestionRequest request) {
        return AnswerResponse.from(assistant
                .orElseThrow(() -> new AssistantUnavailableException("it is not configured"))
                .ask(UUID.fromString(jwt.getSubject()), request.question()));
    }
}
