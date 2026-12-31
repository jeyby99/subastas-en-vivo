package com.liveauctions.api.assistant.adapter.out.rules;

import com.liveauctions.api.assistant.application.port.out.Rules;
import com.liveauctions.api.assistant.domain.Passage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** Reads assistant/rules.md: each "## BR-003 Title" and the text under it is one passage. */
@Component
class RulesFile implements Rules {

    private static final Pattern RULE = Pattern.compile("(?ms)^## (BR-\\d{3}) ([^\\n]+)\\n(.*?)(?=^## |\\z)");

    private final List<Passage> rules;

    RulesFile() throws IOException {
        String file = new ClassPathResource("assistant/rules.md").getContentAsString(StandardCharsets.UTF_8)
                .replace("\r\n", "\n");
        rules = RULE.matcher(file).results().map(RulesFile::passage).toList();
    }

    private static Passage passage(MatchResult rule) {
        return new Passage(rule.group(1), rule.group(2).strip(), rule.group(3).strip());
    }

    @Override
    public List<Passage> all() {
        return rules;
    }
}
