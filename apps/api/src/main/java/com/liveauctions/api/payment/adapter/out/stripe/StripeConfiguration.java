package com.liveauctions.api.payment.adapter.out.stripe;

import com.liveauctions.api.payment.application.port.out.CardProvider;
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
 * never charge a real card. Registering a card also needs STRIPE_PUBLISHABLE_KEY (pk_test_...), with the
 * same rules (GPW-237, criterion 9).
 */
@Configuration
class StripeConfiguration {

    static final String TEST_KEY_PREFIX = "sk_test_";
    static final String TEST_PUBLISHABLE_KEY_PREFIX = "pk_test_";

    private static final Logger log = LoggerFactory.getLogger(StripeConfiguration.class);

    @Bean
    PaymentProvider paymentProvider(@Value("${app.stripe.secret-key}") String secretKey) {
        return providerFor(secretKey);
    }

    @Bean
    CardProvider cardProvider(@Value("${app.stripe.secret-key}") String secretKey,
                              @Value("${app.stripe.publishable-key}") String publishableKey) {
        return cardProviderFor(secretKey, publishableKey);
    }

    static PaymentProvider providerFor(String secretKey) {
        if (isMissing(secretKey)) {
            log.warn("STRIPE_SECRET_KEY is not set: auctions close without charging the winner");
            return new DisabledPaymentProvider();
        }
        requireTestSecretKey(secretKey);
        // Network retries reuse the same idempotency key, so they never charge twice.
        return new StripePaymentProvider(client(secretKey, 10_000, 20_000, 2));
    }

    static CardProvider cardProviderFor(String secretKey, String publishableKey) {
        if (!isMissing(publishableKey) && !publishableKey.startsWith(TEST_PUBLISHABLE_KEY_PREFIX)) {
            throw new IllegalStateException("STRIPE_PUBLISHABLE_KEY must be a Stripe test key (pk_test_...); "
                    + "live keys and secret keys are not allowed");
        }
        if (isMissing(secretKey) || isMissing(publishableKey)) {
            log.warn("STRIPE_SECRET_KEY or STRIPE_PUBLISHABLE_KEY is not set: users cannot register a card");
            return new DisabledCardProvider();
        }
        requireTestSecretKey(secretKey);
        // A user is waiting for up to two calls, and CloudFront gives up after 30 seconds.
        return new StripeCardProvider(client(secretKey, 3_000, 5_000, 1), publishableKey);
    }

    private static boolean isMissing(String key) {
        return key == null || key.isBlank();
    }

    private static void requireTestSecretKey(String secretKey) {
        if (!secretKey.startsWith(TEST_KEY_PREFIX)) {
            throw new IllegalStateException(
                    "STRIPE_SECRET_KEY must be a Stripe test key (sk_test_...); live keys are not allowed");
        }
    }

    private static StripeClient client(String secretKey, int connectTimeout, int readTimeout, int networkRetries) {
        return StripeClient.builder()
                .setApiKey(secretKey)
                .setConnectTimeout(connectTimeout)
                .setReadTimeout(readTimeout)
                .setMaxNetworkRetries(networkRetries)
                .build();
    }
}
