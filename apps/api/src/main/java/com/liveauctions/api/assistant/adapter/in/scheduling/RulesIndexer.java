package com.liveauctions.api.assistant.adapter.in.scheduling;

import com.liveauctions.api.assistant.application.port.in.PrepareRulesUseCase;
import com.liveauctions.api.shared.assistant.AssistantWorker;
import com.liveauctions.api.shared.assistant.ConditionalOnAssistant;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Prepares the rules when the API starts, and again if the vector database was not there or lost them. */
@Component
@ConditionalOnAssistant
class RulesIndexer {

    private final PrepareRulesUseCase rules;
    private final AssistantWorker worker;

    RulesIndexer(PrepareRulesUseCase rules, AssistantWorker worker) {
        this.rules = rules;
        this.worker = worker;
    }

    /** Not before: another thread cannot use the application while Spring is still building it. */
    @EventListener(ApplicationReadyEvent.class)
    void start() {
        worker.repeat("prepare the rules", rules::prepareRules);
    }
}
