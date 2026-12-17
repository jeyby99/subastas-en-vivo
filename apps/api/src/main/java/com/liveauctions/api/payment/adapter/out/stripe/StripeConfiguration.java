package com.liveauctions.api.payment.adapter.out.stripe;

import com.liveauctions.api.payment.application.port.out.PaymentProvider;
import com.stripe.StripeClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Chooses the payment provider from STRIPE_SECRET_KEY (GPW-133, criterion 8): no key turns payments
 * off, a test key (sk_test_...) turns Stripe on, and any other key stops the start, so the platform can
 * never charge a real card.
 */
@Configuration
class StripeConfiguration {

    static final String TEST_KEY_PREFIX = "sk_test_";

    private static final Logger log = LoggerFactory.getLogger(StripeConfiguration.class);

    @Bean
    PaymentProvider paymentProvider(@Value("${app.stripe.secret-key}") String secretKey) {
        return providerFor(secretKey);
    }

    static PaymentProvider providerFor(String secretKey) {
        if (secretKey == null || secretKey.isBlank()) {
            log.warn("STRIPE_SECRET_KEY is not set: auctions close without charging the winner");
            return new DisabledPaymentProvider();
        }
        if (!secretKey.startsWith(TEST_KEY_PREFIX)) {
            throw new IllegalStateException(
                    "STRIPE_SECRET_KEY must be a Stripe test key (sk_test_...); live keys are not allowed");
        }
        StripeClient client = StripeClient.builder()
                .setApiKey(secretKey)
                .setConnectTimeout(10_000)
                .setReadTimeout(20_000)
                // Network retries reuse the same idempotency key, so they never charge twice.
                .setMaxNetworkRetries(2)
                .build();
        return new StripePaymentProvider(client);
    }
}
