package com.liveauctions.api.payment.adapter.in.web;

import com.liveauctions.api.payment.application.port.in.ConfirmPaymentUseCase;
import com.liveauctions.api.payment.application.port.in.ConfirmPaymentUseCase.Confirmation;
import com.liveauctions.api.payment.application.port.in.VerifyCardUseCase;
import com.liveauctions.api.payment.domain.CardEvent;
import com.liveauctions.api.payment.domain.ProviderEvent;
import com.liveauctions.api.payment.domain.VerifiedEvent;
import com.liveauctions.api.shared.web.ApiError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Inbound adapter for Stripe's webhook (GPW-133). Public for Spring Security: the signature is its
 * authentication. The body is taken as raw text, because the signature covers the exact bytes Stripe
 * sent. Every verified event gets 200, also a duplicate or an ignored one, so Stripe stops resending it.
 * The exception is a payment or card event that cannot be read: it gets 500, so Stripe does send it again.
 */
@RestController
class StripeWebhookController {

    private static final Logger log = LoggerFactory.getLogger(StripeWebhookController.class);

    private final StripeSignatureVerifier verifier;
    private final ConfirmPaymentUseCase confirmPayment;
    private final VerifyCardUseCase verifyCard;

    StripeWebhookController(StripeSignatureVerifier verifier, ConfirmPaymentUseCase confirmPayment,
                            VerifyCardUseCase verifyCard) {
        this.verifier = verifier;
        this.confirmPayment = confirmPayment;
        this.verifyCard = verifyCard;
    }

    @PostMapping("/api/webhooks/stripe")
    ResponseEntity<WebhookReceipt> receive(@RequestBody(required = false) String payload,
                                                @RequestHeader(name = "Stripe-Signature", required = false)
                                                String signature) {
        return ResponseEntity.ok(WebhookReceipt.of(apply(verifier.verify(payload, signature))));
    }

    private Confirmation apply(VerifiedEvent event) {
        return event instanceof CardEvent card
                ? verifyCard.verify(card)
                : confirmPayment.confirm((ProviderEvent) event);
    }

    /** 400 and nothing changes (criterion 4); the reason stays in the log, not in the answer. */
    @ExceptionHandler(InvalidWebhookException.class)
    ResponseEntity<ApiError> invalid(InvalidWebhookException e) {
        log.warn("Rejected a Stripe webhook: {}", e.getMessage());
        return ResponseEntity.badRequest()
                .body(ApiError.of("INVALID_SIGNATURE", "The request is not a valid signed Stripe event."));
    }
}
