package com.liveauctions.api.auction.adapter.in.graphql;

import com.liveauctions.api.auction.application.port.in.BidFilter;
import graphql.analysis.FieldComplexityEnvironment;
import graphql.analysis.MaxQueryComplexityInstrumentation;
import graphql.execution.instrumentation.Instrumentation;
import graphql.parser.ParserOptions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The maximum size of one query (GPW-156). The request limits of GPW-226 count requests, but one GraphQL request
 * can ask for the same thing many times. There is no limit of depth, because the schema has no cycles.
 */
@Configuration(proxyBeanMethods = false)
class GraphQlLimits {

    /** All the fields of the list with its 20 newest bids fit. Two lists do not. */
    private static final int MAXIMUM_COST = 100;
    private static final int COST_OF_AN_ALIAS = 20;

    /** The cost does not count __typename, so the text of the query has its own limit. */
    static final ParserOptions SHORT_TEXT = ParserOptions.getDefaultOperationParserOptions()
            .transform(options -> options.maxTokens(1_000).maxCharacters(10_000));

    @Bean
    Instrumentation maximumCost() {
        return new MaxQueryComplexityInstrumentation(MAXIMUM_COST, GraphQlLimits::cost);
    }

    /** An alias has a price, because it is the way to ask for a long text such as the description many times. */
    private static int cost(FieldComplexityEnvironment field, int costOfItsFields) {
        int cost = switch (field.getField().getName()) {
            case "auctions", "auction" -> 40;
            case "bids" -> costOfTheBids(field);
            default -> 1;
        };
        return cost + costOfItsFields + (field.getField().getAlias() == null ? 0 : COST_OF_AN_ALIAS);
    }

    /** The list reads them for every auction, so there each bid costs 1. A number that is not valid reads nothing. */
    private static int costOfTheBids(FieldComplexityEnvironment bids) {
        boolean ofEveryAuction = bids.getParentEnvironment().getField().getName().equals("auctions");
        int first = (int) bids.getArguments().get("first");
        return ofEveryAuction && first <= BidFilter.MAXIMUM ? Math.max(10, first) : 10;
    }
}
