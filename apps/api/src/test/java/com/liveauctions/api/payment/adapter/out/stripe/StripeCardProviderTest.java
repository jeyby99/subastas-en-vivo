package com.liveauctions.api.payment.adapter.out.stripe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.liveauctions.api.payment.application.port.out.PaymentProviderException;
import com.liveauctions.api.payment.domain.CardSetup;
import com.stripe.StripeClient;
import com.stripe.net.HttpClient;
import com.stripe.net.HttpHeaders;
import com.stripe.net.StripeRequest;
import com.stripe.net.StripeResponse;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** GPW-237: the exact requests that Stripe's SDK would send, read in its HTTP client. No network calls. */
class StripeCardProviderTest {

    private record Received(String request, String idempotencyKey, List<String> form) {
    }

    private final List<Received> requests = new ArrayList<>();
    private int status = 200;
    private String answer;

    private final HttpClient stripe = new HttpClient() {
        @Override
        public StripeResponse request(StripeRequest request) {
            String body = new String(request.content().byteArrayContent(), StandardCharsets.UTF_8);
            requests.add(new Received(request.method() + " " + request.url(),
                    request.headers().firstValue("Idempotency-Key").orElse(null),
                    Arrays.stream(body.split("&")).map(pair -> URLDecoder.decode(pair, StandardCharsets.UTF_8))
                            .sorted().toList()));
            return new StripeResponse(status, HttpHeaders.of(Map.of()), answer);
        }
    };

    private final StripeCardProvider provider = new StripeCardProvider(StripeClient.builder()
            .setApiKey("sk_test_not-a-real-key")
            .setHttpClient(stripe)
            .setMaxNetworkRetries(0)
            .build(), "pk_test_not-a-real-key");

    @Test
    void aCustomerCarriesOnlyTheUserIdAndAKeyMadeFromIt() {
        UUID user = UUID.randomUUID();
        answer = "{\"id\":\"cus_1\",\"object\":\"customer\"}";

        assertThat(provider.createCustomer(user)).isEqualTo("cus_1");

        assertThat(requests).containsExactly(
                new Received("POST https://api.stripe.com/v1/customers", "customer-" + user, List.of("metadata[userId]=" + user)));
    }

    @Test
    void aRegistrationAcceptsOnlyCardsToChargeLater() {
        UUID registration = UUID.randomUUID();
        answer = "{\"id\":\"seti_1\",\"object\":\"setup_intent\",\"client_secret\":\"seti_1_secret_x\"}";

        CardSetup setup = provider.startRegistration(registration, "cus_1");

        assertThat(setup).isEqualTo(new CardSetup("seti_1", "seti_1_secret_x", "pk_test_not-a-real-key"));
        assertThat(requests).containsExactly(new Received("POST https://api.stripe.com/v1/setup_intents", registration.toString(),
                List.of("allowed_payment_method_types[0]=card", "customer=cus_1",
                        "metadata[registrationId]=" + registration, "usage=off_session")));
    }

    @Test
    void aFailureOfStripeIsTranslatedWithoutItsMessage() {
        status = 503;
        answer = "{\"error\":{\"message\":\"Stripe is down\"}}";
        assertThat(failure().isRetryable()).isTrue();

        status = 401;
        answer = "{\"error\":{\"message\":\"Invalid API Key provided: sk_test_****1234\"}}";
        PaymentProviderException wrongKey = failure();
        assertThat(wrongKey.isRetryable()).isFalse();
        assertThat(wrongKey.reason()).isEqualTo("HTTP 401 AuthenticationException");
        assertThat(wrongKey.getMessage()).doesNotContain("sk_");
    }

    private PaymentProviderException failure() {
        return catchThrowableOfType(PaymentProviderException.class, () -> provider.createCustomer(UUID.randomUUID()));
    }
}
