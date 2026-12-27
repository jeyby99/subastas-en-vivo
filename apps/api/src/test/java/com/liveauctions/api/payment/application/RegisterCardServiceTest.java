package com.liveauctions.api.payment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.liveauctions.api.payment.application.InMemoryCards.SimulatedCardProvider;
import com.liveauctions.api.payment.application.port.out.PaymentProviderException;
import com.liveauctions.api.payment.domain.CardSetup;
import com.liveauctions.api.payment.domain.PaymentsUnavailableException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** GPW-237, criteria 1 and 9: starting a card registration. */
class RegisterCardServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-27T15:00:00Z");
    private static final UUID USER = UUID.randomUUID();

    private final InMemoryCards cards = new InMemoryCards();
    private final SimulatedCardProvider provider = new SimulatedCardProvider(cards);
    private final RegisterCardService service = new RegisterCardService(provider, cards, cards.transactions,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void theFirstRegistrationCreatesTheCustomerAndIsSavedWithoutACard() {
        CardSetup setup = service.start(USER);

        assertThat(cards.customers).containsEntry(USER, "cus_" + USER);
        assertThat(cards.registrations).singleElement().satisfies(registration -> {
            assertThat(registration.userId()).isEqualTo(USER);
            assertThat(registration.setupReference()).isEqualTo(setup.reference());
            assertThat(registration.startedAt()).isEqualTo(NOW);
            assertThat(setup.clientSecret()).isEqualTo("secret_" + registration.id());
        });
        assertThat(setup.publishableKey()).isEqualTo("pk_test_simulated");
        assertThat(cards.verifiedCards).isEmpty();
        assertThat(cards.verifiedUsers).isEmpty();
    }

    @Test
    void theNextRegistrationsOfAUserUseTheSameCustomer() {
        CardSetup first = service.start(USER);
        CardSetup second = service.start(USER);

        assertThat(provider.customersCreated).containsExactly(USER);
        assertThat(provider.registrationsStarted).containsExactly("cus_" + USER, "cus_" + USER);
        assertThat(second.reference()).isNotEqualTo(first.reference());
        assertThat(cards.registrations).hasSize(2);
    }

    @Test
    void withPaymentsOffNothingIsSavedAndTheProviderIsNotCalled() {
        provider.enabled = false;

        assertThatThrownBy(() -> service.start(USER)).isInstanceOf(PaymentsUnavailableException.class);

        assertThat(provider.customersCreated).isEmpty();
        assertNothingSaved();
    }

    @Test
    void whenTheProviderDoesNotAnswerNothingIsSaved() {
        provider.customerFailure = new PaymentProviderException("simulated timeout", null);

        assertThatThrownBy(() -> service.start(USER)).isInstanceOf(PaymentsUnavailableException.class);

        assertNothingSaved();
    }

    @Test
    void whenOnlyTheSecondCallFailsNothingIsSavedEither() {
        provider.registrationFailure = PaymentProviderException.permanent("simulated invalid request",
                "HTTP 400 parameter_unknown", null);

        assertThatThrownBy(() -> service.start(USER)).isInstanceOf(PaymentsUnavailableException.class)
                .hasMessageNotContaining("parameter_unknown");

        assertNothingSaved();
    }

    @Test
    void theClientSecretIsNotInTheTextOfTheSetup() {
        assertThat(service.start(USER).toString()).contains("seti_").doesNotContain("secret_");
    }

    private void assertNothingSaved() {
        assertThat(cards.customers).isEmpty();
        assertThat(cards.registrations).isEmpty();
    }
}
