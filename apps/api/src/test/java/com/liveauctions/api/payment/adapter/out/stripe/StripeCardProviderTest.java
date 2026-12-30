package com.liveauctions.api.payment.adapter.out.stripe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.liveauctions.api.payment.adapter.out.stripe.RecordingStripe.Received;
import com.liveauctions.api.payment.application.port.out.PaymentProviderException;
import com.liveauctions.api.payment.domain.CardSetup;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** GPW-237: the exact requests that Stripe's SDK would send, read in its HTTP client. No network calls. */
class StripeCardProviderTest {

    private final RecordingStripe stripe = new RecordingStripe();
    private final StripeCardProvider provider = new StripeCardProvider(stripe.client(), "pk_test_not-a-real-key");

    @Test
    void aCustomerCarriesOnlyTheUserIdAndAKeyMadeFromIt() {
        UUID user = UUID.randomUUID();
        stripe.answer = "{\"id\":\"cus_1\",\"object\":\"customer\"}";

        assertThat(provider.createCustomer(user)).isEqualTo("cus_1");

        assertThat(stripe.requests).containsExactly(
                new Received("POST https://api.stripe.com/v1/customers", "customer-" + user, List.of("metadata[userId]=" + user)));
    }

    @Test
    void aRegistrationAcceptsOnlyCardsToChargeLater() {
        UUID registration = UUID.randomUUID();
        stripe.answer = "{\"id\":\"seti_1\",\"object\":\"setup_intent\",\"client_secret\":\"seti_1_secret_x\"}";

        CardSetup setup = provider.startRegistration(registration, "cus_1");

        assertThat(setup).isEqualTo(new CardSetup("seti_1", "seti_1_secret_x", "pk_test_not-a-real-key"));
        assertThat(stripe.requests).containsExactly(new Received("POST https://api.stripe.com/v1/setup_intents", registration.toString(),
                List.of("allowed_payment_method_types[0]=card", "customer=cus_1",
                        "metadata[registrationId]=" + registration, "usage=off_session")));
    }

    @Test
    void aFailureOfStripeIsTranslatedWithoutItsMessage() {
        stripe.status = 503;
        stripe.answer = "{\"error\":{\"message\":\"Stripe is down\"}}";
        assertThat(failure().isRetryable()).isTrue();

        stripe.status = 401;
        stripe.answer = "{\"error\":{\"message\":\"Invalid API Key provided: sk_test_****1234\"}}";
        PaymentProviderException wrongKey = failure();
        assertThat(wrongKey.isRetryable()).isFalse();
        assertThat(wrongKey.reason()).isEqualTo("HTTP 401 AuthenticationException");
        assertThat(wrongKey.getMessage()).doesNotContain("sk_");
    }

    private PaymentProviderException failure() {
        return catchThrowableOfType(PaymentProviderException.class, () -> provider.createCustomer(UUID.randomUUID()));
    }
}
