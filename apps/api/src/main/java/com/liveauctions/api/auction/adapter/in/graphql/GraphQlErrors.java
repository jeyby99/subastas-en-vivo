package com.liveauctions.api.auction.adapter.in.graphql;

import com.liveauctions.api.auction.domain.AuctionNotFoundException;
import com.liveauctions.api.auction.domain.InvalidAuctionException;
import com.liveauctions.api.shared.web.ApiError;
import graphql.GraphQLContext;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.schema.DataFetchingEnvironment;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.graphql.execution.DataFetcherExceptionResolverAdapter;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.stereotype.Component;
import org.springframework.validation.BindException;

/** The errors of ApiExceptionHandler for GraphQL (GPW-156): "code" and "params" go in the extensions. */
@Component
class GraphQlErrors extends DataFetcherExceptionResolverAdapter {

    private static final Logger log = LoggerFactory.getLogger(GraphQlErrors.class);
    private static final String LAST_FAILURE = GraphQlErrors.class.getName();

    @Override
    protected GraphQLError resolveToSingleError(Throwable e, DataFetchingEnvironment query) {
        if (e instanceof AuctionNotFoundException) {
            return notFound(query);
        }
        if (e instanceof InvalidAuctionException invalid) {
            return error(query, ErrorType.BAD_REQUEST, ApiError.invalidField(invalid.field(), e.getMessage()));
        }
        if (e instanceof BindException) {
            // Only an identifier gets here: the schema already checked the other types. No auction has an id that is
            // not a UUID, as in REST.
            return query.getArguments().containsKey("id") ? notFound(query) : error(query, ErrorType.BAD_REQUEST,
                    ApiError.invalidField("bidderId", "The value of bidderId is not valid."));
        }
        logOnce(e, query.getGraphQlContext());
        return error(query, ErrorType.INTERNAL_ERROR,
                ApiError.of("INTERNAL_ERROR", "Something went wrong. Please try again."));
    }

    /** When the query of the bids fails, each auction of the list gets the same exception. */
    private static void logOnce(Throwable e, GraphQLContext request) {
        if (request.get(LAST_FAILURE) != e) {
            request.put(LAST_FAILURE, e);
            log.error("Unexpected error in a GraphQL query", e);
        }
    }

    private static GraphQLError notFound(DataFetchingEnvironment query) {
        return error(query, ErrorType.NOT_FOUND, ApiError.of("NOT_FOUND", "The auction does not exist."));
    }

    private static GraphQLError error(DataFetchingEnvironment query, ErrorType type, ApiError error) {
        return GraphqlErrorBuilder.newError(query).errorType(type).message(error.message())
                .extensions(Map.of("code", error.code(), "params", error.params())).build();
    }
}
