package com.liveauctions.api.assistant.adapter.out.rules;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.assistant.domain.Passage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class RulesFileTest {

    private static final Path MATRIX = Path.of("..", "..", "docs", "quality", "business-rules-matrix.md");

    private final RulesFile rules = rulesFile();

    @Test
    void eachRuleIsOnePassage() {
        assertThat(rules.all()).hasSize(17).doesNotHaveDuplicates()
                .allSatisfy(rule -> assertThat(rule.text()).hasSizeBetween(40, 400).doesNotContain("##"));
        assertThat(rules.all()).filteredOn(rule -> rule.id().equals("BR-003")).singleElement()
                .satisfies(rule -> assertThat(rule.text()).contains("5 dólares"));
    }

    /** The assistant must not promise a rule that is not built: the matrix says which ones are. */
    @Test
    void theAssistantOnlyKnowsRulesThatAreBuilt() throws IOException {
        String matrix = matrix();
        String notBuilt = matrix.substring(matrix.indexOf("## Rules not built"), matrix.indexOf("## How it was checked"));
        String built = matrix.substring(matrix.indexOf("## Built rules"), matrix.indexOf("## Rules not built"));

        Set<String> known = rules.all().stream().map(Passage::id).collect(Collectors.toCollection(TreeSet::new));

        assertThat(known).isSubsetOf(codes(built)).doesNotContainAnyElementsOf(codes(notBuilt));
    }

    /** The matrix says that this ends with GPW-66. Then both texts change together, or this test fails. */
    @Test
    void theAssistantSaysWhichCardPaysWhenTheWinnerHasNone() throws IOException {
        boolean paysWithTheTestCard = matrix()
                .contains("a winner without a verified card still pays with the shared Stripe test card");

        assertThat(rules.all()).filteredOn(rule -> rule.id().equals("BR-010")).singleElement()
                .satisfies(rule -> assertThat(rule.text().contains("no registró una tarjeta"))
                        .isEqualTo(paysWithTheTestCard));
    }

    private static String matrix() throws IOException {
        return Files.readString(MATRIX).replace("\r\n", "\n");
    }

    private static Set<String> codes(String text) {
        return Pattern.compile("BR-\\d{3}").matcher(text).results().map(match -> match.group())
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static RulesFile rulesFile() {
        try {
            return new RulesFile();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }
}
