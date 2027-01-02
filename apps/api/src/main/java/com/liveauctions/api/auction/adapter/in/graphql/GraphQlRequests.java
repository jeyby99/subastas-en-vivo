package com.liveauctions.api.auction.adapter.in.graphql;

import com.liveauctions.api.shared.monitoring.HiddenFailures;
import graphql.ErrorType;
import graphql.parser.ParserOptions;
import java.util.Map;
import java.util.Set;
import org.springframework.graphql.server.WebGraphQlInterceptor;
import org.springframework.graphql.server.WebGraphQlRequest;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/** What happens around each GraphQL request (GPW-156): the limit of its text, and the count of the failures. */
@Component
class GraphQlRequests implements WebGraphQlInterceptor {

    /** The last two are a mistake in the schema: a field has a value that its type does not allow. */
    private static final Set<Object> FAILURES = Set.of(org.springframework.graphql.execution.ErrorType.INTERNAL_ERROR,
            ErrorType.DataFetchingException, ErrorType.NullValueInNonNullableField);

    private final HiddenFailures failures;

    GraphQlRequests(HiddenFailures failures) {
        this.failures = failures;
    }

    @Override
    public Mono<WebGraphQlResponse> intercept(WebGraphQlRequest request, Chain chain) {
        request.configureExecutionInput((input, builder) ->
                builder.graphQLContext(Map.of(ParserOptions.class, GraphQlLimits.SHORT_TEXT)).build());
        return chain.next(request).doOnNext(response -> {
            if (response.getErrors().stream().anyMatch(error -> FAILURES.contains(error.getErrorType()))) {
                failures.count();
            }
        });
    }
}
