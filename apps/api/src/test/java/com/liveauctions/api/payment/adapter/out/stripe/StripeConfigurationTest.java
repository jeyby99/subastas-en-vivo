package com.liveauctions.api.payment.adapter.out.stripe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** GPW-133, criterion 8: which keys turn payments on, off, or stop the start. No network calls. */
class StripeConfigurationTest {

    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    void withoutAKeyPaymentsAreOff(String key) {
        assertThat(StripeConfiguration.providerFor(key).isEnabled()).isFalse();
        assertThat(StripeConfiguration.providerFor(null).isEnabled()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"sk_live_not-a-real-key", "rk_live_not-a-real-key", "pk_test_not-a-secret-key",
            "not-a-stripe-key"})
    void anyKeyThatIsNotATestSecretKeyStopsTheStart(String key) {
        assertThatThrownBy(() -> StripeConfiguration.providerFor(key))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("sk_test_");
    }

    @Test
    void aTestKeyTurnsStripeOn() {
        assertThat(StripeConfiguration.providerFor("sk_test_not-a-real-key"))
                .isInstanceOf(StripePaymentProvider.class)
                .matches(provider -> provider.isEnabled());
    }

    /** GPW-237, criterion 9: registering a card needs both keys. */
    @ParameterizedTest
    @CsvSource(value = {"NULL,NULL", "'',pk_test_not-a-real-key", "sk_test_not-a-real-key,''",
            "sk_test_not-a-real-key,NULL"}, nullValues = "NULL")
    void withoutOneOfTheTwoKeysCardsAreOff(String secretKey, String publishableKey) {
        assertThat(StripeConfiguration.cardProviderFor(secretKey, publishableKey).isEnabled()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"pk_live_not-a-real-key", "sk_test_not-a-real-key", "not-a-stripe-key"})
    void anyPublishableKeyThatIsNotATestOneStopsTheStartAndIsNotPrinted(String key) {
        assertThatThrownBy(() -> StripeConfiguration.cardProviderFor("sk_test_not-a-real-key", key))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("pk_test_")
                .hasMessageNotContaining(key);
        assertThatThrownBy(() -> StripeConfiguration.cardProviderFor("", key))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aLiveSecretKeyIsRefusedForCardsToo() {
        assertThatThrownBy(() -> StripeConfiguration.cardProviderFor("sk_live_not-a-real-key", "pk_test_x"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("sk_test_");
    }

    @Test
    void theTwoTestKeysTurnCardsOn() {
        assertThat(StripeConfiguration.cardProviderFor("sk_test_not-a-real-key", "pk_test_not-a-real-key"))
                .isInstanceOf(StripeCardProvider.class)
                .matches(provider -> provider.isEnabled());
    }
}
