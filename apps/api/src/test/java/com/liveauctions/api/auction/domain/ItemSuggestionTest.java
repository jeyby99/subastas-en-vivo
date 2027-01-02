package com.liveauctions.api.auction.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** GPW-152, criterion 9: whatever the model writes, the form gets a plain title and a plain description. */
class ItemSuggestionTest {

    @Test
    void aGoodAnswerStaysAsItIs() {
        ItemSuggestion suggestion = ItemSuggestion.from("Guitarra acústica", "Cuerpo de madera.\nIncluye funda.");

        assertThat(suggestion.title()).isEqualTo("Guitarra acústica");
        assertThat(suggestion.description()).isEqualTo("Cuerpo de madera.\nIncluye funda.");
    }

    @Test
    void theTagsOfHtmlAreRemoved() {
        ItemSuggestion suggestion = ItemSuggestion.from("<h1 class=\"x\">Guitarra</h1>",
                "<p>Mide < 1 m</p><script src='https://example.test/x.js'></script><img src=x onerror=alert(1)>");

        assertThat(suggestion.title()).isEqualTo("Guitarra");
        assertThat(suggestion.description()).isEqualTo("Mide < 1 m");
    }

    @Test
    void theTitleIsOneLineAndNoControlCharacterStays() {
        ItemSuggestion suggestion = ItemSuggestion.from("  Guitarra\n\tacústica\u0000 ", "Buen\u0007 estado\r\nCon funda");

        assertThat(suggestion.title()).isEqualTo("Guitarra acústica");
        assertThat(suggestion.description()).isEqualTo("Buen estado\nCon funda");
    }

    @Test
    void longTextsAreCutToWhatPublishingAccepts() {
        ItemSuggestion suggestion = ItemSuggestion.from("t".repeat(500), "d".repeat(5_000));

        assertThat(suggestion.title()).hasSize(120);
        assertThat(suggestion.description()).hasSize(2_000);
        assertThatCode(() -> new NewAuction(suggestion.title(), suggestion.description(), Category.MUSIC,
                BigDecimal.TEN, Instant.now(), null)).doesNotThrowAnyException();
    }

    /** Half an emoji is not a character: it would reach the form as "?". */
    @Test
    void theCutNeverLeavesHalfACharacter() {
        assertThat(ItemSuggestion.from("t".repeat(119) + "🎸", "").title()).isEqualTo("t".repeat(119));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  ", "ab", "<b></b>"})
    void withoutATitleThereIsNoSuggestion(String title) {
        assertThatThrownBy(() -> ItemSuggestion.from(title, "Cuerpo de madera."))
                .isInstanceOf(SuggestionUnavailableException.class).hasMessageNotContaining("madera");
    }

    /** Publishing accepts an item without a description. */
    @Test
    void theDescriptionCanBeMissing() {
        assertThat(ItemSuggestion.from("Guitarra", null).description()).isEmpty();
    }
}
