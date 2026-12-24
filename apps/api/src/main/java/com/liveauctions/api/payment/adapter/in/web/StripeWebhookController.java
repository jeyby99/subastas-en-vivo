package com.liveauctions.api.payment.adapter.in.web;

import com.liveauctions.api.payment.application.port.in.ConfirmPaymentUseCase;
import com.liveauctions.api.payment.domain.ProviderEvent;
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
 * The exception is a payment event that cannot be read: it gets 500, so Stripe does send it again.
 */
@RestController
class StripeWebhookController {

    private static final Logger log = LoggerFactory.getLogger(StripeWebhookController.class);

    private final StripeSignatureVerifier verifier;
    private final ConfirmPaymentUseCase confirmPayment;

    StripeWebhookController(StripeSignatureVerifier verifier, ConfirmPaymentUseCase confirmPayment) {
        this.verifier = verifier;
        this.confirmPayment = confirmPayment;
    }

    @PostMapping("/api/webhooks/stripe")
    ResponseEntity<WebhookReceipt> receive(@RequestBody(required = false) String payload,
                                                @RequestHeader(name = "Stripe-Signature", required = false)
                                                String signature) {
        ProviderEvent event = verifier.verify(payload, signature);
        ConfirmPaymentUseCase.Confirmation result = confirmPayment.confirm(event);
        return ResponseEntity.ok(WebhookReceipt.of(result));
    }

    /** 400 and nothing changes (criterion 4); the reason stays in the log, not in the answer. */
    @ExceptionHandler(InvalidWebhookException.class)
    ResponseEntity<ApiError> invalid(InvalidWebhookException e) {
        log.warn("Rejected a Stripe webhook: {}", e.getMessage());
        return ResponseEntity.badRequest()
                .body(ApiError.of("INVALID_SIGNATURE", "The request is not a valid signed Stripe event."));
    }
}
