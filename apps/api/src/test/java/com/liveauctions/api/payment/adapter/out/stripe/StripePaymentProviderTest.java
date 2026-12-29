package com.liveauctions.api.payment.adapter.out.stripe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.liveauctions.api.payment.adapter.out.stripe.RecordingStripe.Received;
import com.liveauctions.api.payment.application.port.out.PaymentProviderException;
import com.liveauctions.api.payment.domain.PaymentRequest;
import com.liveauctions.api.payment.domain.SavedCard;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** GPW-237, criteria 6, 8 and 10: the exact charge that Stripe's SDK would send. No network calls. */
class StripePaymentProviderTest {

    private static final UUID ATTEMPT = UUID.randomUUID();
    private static final UUID AUCTION = UUID.randomUUID();
    private static final SavedCard CARD = new SavedCard("cus_sara", "pm_sara");

    private final RecordingStripe stripe = new RecordingStripe();
    private final StripePaymentProvider provider = new StripePaymentProvider(stripe.client());

    private static PaymentRequest request(SavedCard card) {
        return new PaymentRequest(ATTEMPT, AUCTION, 12_550L, "usd", card);
    }

    /** Stripe refuses a repeated key with other parameters, so a new field here would stop the pending retries. */
    @Test
    void aWinnerWithoutACardIsChargedWithTheSameRequestAsBeforeGpw237() {
        stripe.answer = "{\"id\":\"pi_1\",\"object\":\"payment_intent\"}";

        assertThat(provider.createPayment(request(null))).isEqualTo("pi_1");

        assertThat(stripe.requests).containsExactly(new Received("POST https://api.stripe.com/v1/payment_intents",
                ATTEMPT.toString(), List.of(
                "amount=12550",
                "automatic_payment_methods[allow_redirects]=never",
                "automatic_payment_methods[enabled]=true",
                "confirm=true",
                "currency=usd",
                "description=Live Auctions: winning bid of auction " + AUCTION,
                "metadata[attemptId]=" + ATTEMPT,
                "metadata[auctionId]=" + AUCTION,
                "payment_method=pm_card_visa")));
    }

    @Test
    void aWinnerWithACardIsChargedOnItWithoutBeingPresent() {
        stripe.answer = "{\"id\":\"pi_1\",\"object\":\"payment_intent\"}";

        assertThat(provider.createPayment(request(CARD))).isEqualTo("pi_1");

        assertThat(stripe.requests).singleElement().satisfies(sent -> {
            assertThat(sent.idempotencyKey()).isEqualTo(ATTEMPT.toString());
            assertThat(sent.form()).hasSize(11)
                    .contains("customer=cus_sara", "payment_method=pm_sara", "off_session=true", "confirm=true",
                            "amount=12550", "metadata[attemptId]=" + ATTEMPT)
                    .doesNotContain("payment_method=pm_card_visa");
        });
    }

    /** The answer has the shape that Stripe documents for a declined off-session payment. */
    @Test
    void aDeclinedCardIsAnAnswerWithThePaymentIdAndNotAnError() {
        stripe.status = 402;
        stripe.answer = """
                {"error":{"type":"card_error","code":"card_declined","decline_code":"generic_decline",
                 "message":"Your card was declined.",
                 "payment_intent":{"id":"pi_declined","object":"payment_intent","status":"requires_payment_method"}}}
                """;

        assertThat(provider.createPayment(request(CARD))).isEqualTo("pi_declined");
    }

    @Test
    void aDeclineWithoutAPaymentIdIsStillAPermanentFailure() {
        stripe.status = 402;
        stripe.answer = "{\"error\":{\"type\":\"card_error\",\"code\":\"card_declined\"}}";

        PaymentProviderException failure = catchThrowableOfType(PaymentProviderException.class,
                () -> provider.createPayment(request(CARD)));

        assertThat(failure.isRetryable()).isFalse();
        assertThat(failure.reason()).isEqualTo("HTTP 402 card_declined");
    }
}
