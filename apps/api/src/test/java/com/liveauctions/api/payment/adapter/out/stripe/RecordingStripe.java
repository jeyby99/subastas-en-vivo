package com.liveauctions.api.payment.adapter.out.stripe;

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

/** Plays Stripe inside the HTTP client of its SDK: keeps each request and gives a fixed answer. No network calls. */
final class RecordingStripe extends HttpClient {

    /** A request as it would travel; the form is sorted, with one "name=value" per field. */
    record Received(String request, String idempotencyKey, List<String> form) {
    }

    final List<Received> requests = new ArrayList<>();
    int status = 200;
    String answer;

    StripeClient client() {
        return StripeClient.builder().setApiKey("sk_test_not-a-real-key").setHttpClient(this).setMaxNetworkRetries(0)
                .build();
    }

    @Override
    public StripeResponse request(StripeRequest request) {
        String body = new String(request.content().byteArrayContent(), StandardCharsets.UTF_8);
        requests.add(new Received(request.method() + " " + request.url(),
                request.headers().firstValue("Idempotency-Key").orElse(null),
                Arrays.stream(body.split("&")).map(pair -> URLDecoder.decode(pair, StandardCharsets.UTF_8))
                        .sorted().toList()));
        return new StripeResponse(status, HttpHeaders.of(Map.of()), answer);
    }
}
