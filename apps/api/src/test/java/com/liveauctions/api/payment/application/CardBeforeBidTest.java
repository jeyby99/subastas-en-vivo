package com.liveauctions.api.payment.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.payment.application.InMemoryCards.SimulatedCardProvider;
import com.liveauctions.api.payment.domain.SavedCard;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** GPW-66, BR-001: who must register a card before a bid. */
class CardBeforeBidTest {

    private static final UUID USER = UUID.randomUUID();

    private final InMemoryCards cards = new InMemoryCards();
    private final SimulatedCardProvider provider = new SimulatedCardProvider(cards);
    private final CardBeforeBid rule = new CardBeforeBid(provider, cards);

    @Test
    void onlyAVerifiedCardIsEnough() {
        assertThat(mustRegister()).isTrue();

        new RegisterCardService(provider, cards, cards.transactions, Clock.systemUTC()).start(USER);
        assertThat(mustRegister()).isTrue();

        cards.addVerifiedCard(USER, new SavedCard("cus_1", "pm_1"), Instant.now());
        assertThat(mustRegister()).isFalse();
    }

    /** Without the keys of Stripe nobody can register a card, so nobody could bid. */
    @Test
    void theRuleIsOffWhereNobodyCanRegisterACard() {
        provider.enabled = false;

        assertThat(mustRegister()).isFalse();
    }

    private boolean mustRegister() {
        return cards.transactions.inTransaction(() -> rule.mustRegister(USER));
    }
}
