package com.liveauctions.api.shared.web;

import com.liveauctions.api.assistant.domain.AssistantUnavailableException;
import com.liveauctions.api.assistant.domain.DailyLimitReachedException;
import com.liveauctions.api.assistant.domain.InvalidTextException;
import com.liveauctions.api.auction.domain.AuctionNotFoundException;
import com.liveauctions.api.auction.domain.IdempotencyKeyReusedException;
import com.liveauctions.api.auction.domain.InvalidAuctionException;
import com.liveauctions.api.auction.domain.PaymentPendingException;
import com.liveauctions.api.auction.domain.SuggestionUnavailableException;
import jakarta.servlet.ServletException;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.ErrorResponseException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import com.liveauctions.api.payment.domain.PaymentsUnavailableException;
import com.liveauctions.api.user.domain.EmailTakenException;
import com.liveauctions.api.user.domain.InvalidCredentialsException;
import com.liveauctions.api.user.domain.InvalidUserException;
import com.liveauctions.api.user.domain.UnknownUserException;
import com.liveauctions.api.user.domain.TooManyLoginAttemptsException;
import com.liveauctions.api.auction.domain.AuctionClosedException;
import com.liveauctions.api.auction.domain.BidTooLowException;
import com.liveauctions.api.auction.domain.SellerCannotBidException;
import java.util.Map;

/** Turns exceptions into the contract's error responses. Clients decide by "code", never by "message". */
@RestControllerAdvice
class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(InvalidAuctionException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiError invalidAuction(InvalidAuctionException e) {
        return ApiError.invalidField(e.field(), e.getMessage());
    }

    @ExceptionHandler(AuctionNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    ApiError auctionNotFound() {
        return ApiError.of("NOT_FOUND", "The auction does not exist.");
    }

    @ExceptionHandler(AuctionClosedException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    ApiError auctionClosed(AuctionClosedException e) {
        return ApiError.of("AUCTION_CLOSED", e.getMessage());
    }

    @ExceptionHandler(SellerCannotBidException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    ApiError sellerCannotBid(SellerCannotBidException e) {
        return ApiError.of("SELLER_CANNOT_BID", e.getMessage());
    }

    /** The same Idempotency-Key with other data (GPW-229): nothing was changed. */
    @ExceptionHandler(IdempotencyKeyReusedException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    ApiError idempotencyKeyReused(IdempotencyKeyReusedException e) {
        return ApiError.of("IDEMPOTENCY_KEY_REUSED", e.getMessage());
    }

    /** params.minimum lets the client show the lowest valid amount right away. */
    @ExceptionHandler(BidTooLowException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    ApiError bidTooLow(BidTooLowException e) {
        return new ApiError("BID_TOO_LOW", e.getMessage(), Map.of("minimum", e.minimum()));
    }

    /** params.auctionId lets the client open the purchase to pay (GPW-86). */
    @ExceptionHandler(PaymentPendingException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    ApiError paymentPending(PaymentPendingException e) {
        return new ApiError("PAYMENT_PENDING", e.getMessage(), Map.of("auctionId", e.auctionId()));
    }

    /** A query or path value of the wrong type, e.g. ?status=FINISHED or an id that is not a UUID. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    org.springframework.http.ResponseEntity<ApiError> wrongType(MethodArgumentTypeMismatchException e) {
        if (UUID.class.equals(e.getRequiredType())) {
            // No auction can have an id that is not a UUID.
            return org.springframework.http.ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiError.of("NOT_FOUND", "The auction does not exist."));
        }
        return org.springframework.http.ResponseEntity.badRequest()
                .body(ApiError.invalidField(e.getName(), "The value of " + e.getName() + " is not valid."));
    }

    /** The body is not valid JSON or has a value of the wrong type, e.g. an unknown category. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiError unreadableBody() {
        return ApiError.of("VALIDATION_ERROR", "The request body is not valid JSON for this endpoint.");
    }

        @ExceptionHandler(InvalidUserException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiError invalidUser(InvalidUserException e) {
        return ApiError.invalidField(e.field(), e.getMessage());
    }

    @ExceptionHandler(EmailTakenException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    ApiError emailTaken(EmailTakenException e) {
        return ApiError.of("EMAIL_TAKEN", e.getMessage());
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    ApiError invalidCredentials(InvalidCredentialsException e) {
        return ApiError.of("INVALID_CREDENTIALS", e.getMessage());
    }

    /** The token is valid, but its user was deleted: the client must sign in again. */
    @ExceptionHandler(UnknownUserException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    ApiError unknownUser() {
        return ApiError.of("UNAUTHORIZED", "Sign in to continue.");
    }

    @ExceptionHandler(TooManyLoginAttemptsException.class)
    @ResponseStatus(HttpStatus.TOO_MANY_REQUESTS)
    ApiError tooManyLoginAttempts(TooManyLoginAttemptsException e) {
        return ApiError.of("TOO_MANY_ATTEMPTS", e.getMessage());
    }

    /** The payment provider is off or did not answer (GPW-237). The use case already logged the reason. */
    @ExceptionHandler(PaymentsUnavailableException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    ApiError paymentsUnavailable(PaymentsUnavailableException e) {
        return ApiError.of("PAYMENTS_UNAVAILABLE", e.getMessage());
    }

    /** The text of a search or a question is empty or too long (GPW-153). */
    @ExceptionHandler(InvalidTextException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiError invalidText(InvalidTextException e) {
        return ApiError.invalidField(e.field(), e.getMessage());
    }

    /** One person, or everybody, used up the AI for today (GPW-153). Same answer as RequestLimitFilter. */
    @ExceptionHandler(DailyLimitReachedException.class)
    ResponseEntity<ApiError> dailyLimitReached(DailyLimitReachedException e) {
        long seconds = e.retryAfter().plusNanos(999_999_999).toSeconds(); // rounded up: one day is 86,400 at most
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", String.valueOf(seconds))
                .body(new ApiError("TOO_MANY_REQUESTS", e.getMessage(), Map.of("retryAfterSeconds", seconds)));
    }

    /** No text can be suggested now; the item can still be published (GPW-152). The controller logged the reason. */
    @ExceptionHandler(SuggestionUnavailableException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    ApiError suggestionUnavailable() {
        return ApiError.of("SUGGESTION_UNAVAILABLE", "The suggestion is not available now. Try again later.");
    }

    /** The AI provider or the vector database is off or did not answer (GPW-153). The log has the reason. */
    @ExceptionHandler(AssistantUnavailableException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    ApiError assistantUnavailable(AssistantUnavailableException e) {
        log.warn("The assistant did not answer: {}", e.getMessage());
        return ApiError.of("ASSISTANT_UNAVAILABLE", "The assistant is not available now. Try again later.");
    }

    /**
     * Requests Spring rejects before our code runs: no such path (also /ws/...), wrong method or
     * content type. They are client errors with their own status, logged at WARN. Before GPW-142 they
     * fell into the catch-all below as 500s; now every ERROR log is a Sentry event, so anyone could use
     * up the monthly quota with them without signing in.
     */
    @ExceptionHandler({ServletException.class, ErrorResponseException.class})
    ResponseEntity<ApiError> rejectedBySpring(Exception e) {
        if (!(e instanceof ErrorResponse response) || response.getStatusCode().is5xxServerError()) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(unexpected(e));
        }
        HttpStatusCode status = response.getStatusCode();
        log.warn("Request rejected with {}: {}", status.value(), e.getMessage());
        ApiError error = status.value() == HttpStatus.NOT_FOUND.value()
                ? ApiError.of("NOT_FOUND", "The resource does not exist.")
                : ApiError.of("VALIDATION_ERROR", "The request is not valid for this endpoint.");
        return ResponseEntity.status(status).headers(response.getHeaders()).body(error);
    }

    /** Anything unexpected: log it for us, and never send the stack trace to the client. */
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    ApiError unexpected(Exception e) {
        log.error("Unexpected error", e);
        return ApiError.of("INTERNAL_ERROR", "Something went wrong. Please try again.");
    }
}