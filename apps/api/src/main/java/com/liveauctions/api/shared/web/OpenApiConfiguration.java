package com.liveauctions.api.shared.web;

import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.examples.Example;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * The OpenAPI document that springdoc generates for Swagger UI (GPW-132). springdoc reads the
 * paths, parameters and schemas from the controllers; this class adds what it cannot know: the
 * tags, which operations are public, and the status codes of docs/api/openapi.yaml. Every other
 * operation needs the JWT of POST /api/auth/login ("Authorize" button).
 */
@Configuration
class OpenApiConfiguration {

    static final String BEARER_AUTH = "bearerAuth";
    /** The token of Keycloak, and the tag of the operations that need it (GPW-146). */
    static final String STAFF_AUTH = "staffAuth";
    private static final String STAFF = "Staff";

    /** Swagger UI page; springdoc serves its files under /api/docs/swagger-ui/ (application.properties). */
    static final String SWAGGER_UI = "/api/docs/swagger-ui/index.html";

    /**
     * What docs/api/openapi.yaml says about one operation: its tag, whether it needs no token, its status
     * codes and the error codes it can answer. OpenApiContractTest keeps both in step.
     */
    record ContractOperation(String tag, boolean isPublic, List<String> statuses, List<String> errors) {
    }

    /** One error answer as Swagger UI shows it. */
    record ErrorExample(String status, String message, Map<String, Object> params) {
    }

    /** Every error code of the contract, with its status and an example. Same text as docs/api/openapi.yaml. */
    static final Map<String, ErrorExample> ERRORS = Map.ofEntries(
            Map.entry("VALIDATION_ERROR", new ErrorExample("400", "The title must have at least 3 characters.",
                    Map.of("field", "title"))),
            Map.entry("INVALID_SIGNATURE", new ErrorExample("400", "The request is not a valid signed Stripe event.",
                    Map.of())),
            Map.entry("UNAUTHORIZED", new ErrorExample("401", "Sign in to continue.", Map.of())),
            Map.entry("INVALID_CREDENTIALS", new ErrorExample("401", "Wrong email or password.", Map.of())),
            Map.entry("FORBIDDEN", new ErrorExample("403", "You do not have permission to do this.", Map.of())),
            Map.entry("SELLER_CANNOT_BID", new ErrorExample("403", "You cannot bid on your own auction.", Map.of())),
            Map.entry("NOT_FOUND", new ErrorExample("404", "The auction does not exist.", Map.of())),
            Map.entry("EMAIL_TAKEN", new ErrorExample("409", "An account with that email already exists.", Map.of())),
            Map.entry("AUCTION_CLOSED", new ErrorExample("409", "The auction is already closed.", Map.of())),
            Map.entry("IDEMPOTENCY_KEY_REUSED", new ErrorExample("409",
                    "This Idempotency-Key was already used with other data.", Map.of())),
            Map.entry("BID_TOO_LOW", new ErrorExample("409", "The minimum bid is 125.00.", Map.of("minimum", 125.00))),
            Map.entry("PAYMENT_PENDING", new ErrorExample("409",
                    "You have a pending payment. Pay it with another card to bid again.",
                    Map.of("auctionId", "7f3f7c1e-52a8-4f0a-9a55-6f3b1a0c9d21"))),
            Map.entry("TOO_MANY_ATTEMPTS", new ErrorExample("429",
                    "Too many failed sign-ins. Try again in 15 minutes.", Map.of())),
            Map.entry("TOO_MANY_REQUESTS", new ErrorExample("429",
                    "Too many requests. Try again in a few seconds.", Map.of("retryAfterSeconds", 42))),
            Map.entry("PAYMENTS_UNAVAILABLE", new ErrorExample("503",
                    "Card registration is not available now. Try again later.", Map.of())),
            Map.entry("STAFF_SIGN_IN_UNAVAILABLE", new ErrorExample("503",
                    "The staff sign-in is not available now. Try again later.", Map.of())),
            Map.entry("ASSISTANT_UNAVAILABLE", new ErrorExample("503",
                    "The assistant is not available now. Try again later.", Map.of())),
            Map.entry("SUGGESTION_UNAVAILABLE", new ErrorExample("503",
                    "The suggestion is not available now. Try again later.", Map.of())));

    /** Key: "METHOD path", as in docs/api/openapi.yaml. */
    static final Map<String, ContractOperation> CONTRACT = Map.ofEntries(
            Map.entry("POST /api/auth/register", new ContractOperation("Auth", true, List.of("201", "400", "409", "429"),
                    List.of("VALIDATION_ERROR", "EMAIL_TAKEN", "TOO_MANY_REQUESTS"))),
            Map.entry("POST /api/auth/login", new ContractOperation("Auth", true, List.of("200", "400", "401", "429"),
                    List.of("VALIDATION_ERROR", "INVALID_CREDENTIALS", "TOO_MANY_ATTEMPTS", "TOO_MANY_REQUESTS"))),
            Map.entry("GET /api/auth/me", new ContractOperation("Auth", false, List.of("200", "401", "429"),
                    List.of("UNAUTHORIZED", "TOO_MANY_REQUESTS"))),
            Map.entry("GET /api/auctions", new ContractOperation("Auctions", true, List.of("200", "400", "429"),
                    List.of("VALIDATION_ERROR", "TOO_MANY_REQUESTS"))),
            Map.entry("POST /api/auctions", new ContractOperation("Auctions", false,
                    List.of("201", "200", "400", "401", "403", "409", "429"),
                    List.of("VALIDATION_ERROR", "UNAUTHORIZED", "FORBIDDEN", "IDEMPOTENCY_KEY_REUSED",
                            "TOO_MANY_REQUESTS"))),
            Map.entry("POST /api/auctions/suggestion", new ContractOperation("Auctions", false,
                    List.of("200", "400", "401", "403", "429", "503"),
                    List.of("VALIDATION_ERROR", "UNAUTHORIZED", "FORBIDDEN", "TOO_MANY_REQUESTS",
                            "SUGGESTION_UNAVAILABLE"))),
            Map.entry("GET /api/auctions/{id}", new ContractOperation("Auctions", true, List.of("200", "404", "429"),
                    List.of("NOT_FOUND", "TOO_MANY_REQUESTS"))),
            Map.entry("GET /api/auctions/{id}/bids", new ContractOperation("Bids", true, List.of("200", "404", "429"),
                    List.of("NOT_FOUND", "TOO_MANY_REQUESTS"))),
            Map.entry("POST /api/auctions/{id}/bids", new ContractOperation("Bids", false,
                    List.of("201", "200", "400", "401", "403", "404", "409", "429"),
                    List.of("VALIDATION_ERROR", "UNAUTHORIZED", "FORBIDDEN", "SELLER_CANNOT_BID", "NOT_FOUND",
                            "AUCTION_CLOSED", "BID_TOO_LOW", "IDEMPOTENCY_KEY_REUSED", "PAYMENT_PENDING",
                            "TOO_MANY_REQUESTS"))),
            Map.entry("POST /api/payments/card-registrations", new ContractOperation("Payments", false,
                    List.of("201", "401", "429", "503"),
                    List.of("UNAUTHORIZED", "TOO_MANY_REQUESTS", "PAYMENTS_UNAVAILABLE"))),
            Map.entry("POST /api/assistant/auction-search", assistantOperation()),
            Map.entry("POST /api/assistant/questions", assistantOperation()),
            // Called by Stripe, not by the apps; its Stripe-Signature replaces the JWT (GPW-133).
            Map.entry("POST /api/webhooks/stripe", new ContractOperation("Payments", true, List.of("200", "400"),
                    List.of("INVALID_SIGNATURE"))),
            Map.entry("GET /api/admin/auctions", new ContractOperation(STAFF, false,
                    List.of("200", "400", "401", "403", "404", "429", "503"),
                    List.of("VALIDATION_ERROR", "UNAUTHORIZED", "FORBIDDEN", "NOT_FOUND", "TOO_MANY_REQUESTS",
                            "STAFF_SIGN_IN_UNAVAILABLE"))),
            Map.entry("GET /api/admin/auctions/{id}/audit", new ContractOperation(STAFF, false,
                    List.of("200", "401", "403", "404", "429", "503"),
                    List.of("UNAUTHORIZED", "FORBIDDEN", "NOT_FOUND", "TOO_MANY_REQUESTS",
                            "STAFF_SIGN_IN_UNAVAILABLE"))));

    private static final Map<String, String> DESCRIPTIONS = Map.of(
            "200", "OK",
            "201", "Created",
            "400", "The request is not valid (VALIDATION_ERROR), or the Stripe signature is not (INVALID_SIGNATURE)",
            "401", "No valid token, or wrong e-mail or password",
            "403", "The user's role cannot do this",
            "404", "The auction does not exist, or the staff routes are off here",
            "409", "Conflicts with the current state, e.g. EMAIL_TAKEN, AUCTION_CLOSED, BID_TOO_LOW, PAYMENT_PENDING or "
                    + "IDEMPOTENCY_KEY_REUSED",
            "429", "Too many requests (TOO_MANY_REQUESTS, see Retry-After) or failed sign-ins (TOO_MANY_ATTEMPTS)",
            "503", "The service behind this operation is off or did not answer (PAYMENTS_UNAVAILABLE, "
                    + "STAFF_SIGN_IN_UNAVAILABLE, ASSISTANT_UNAVAILABLE or SUGGESTION_UNAVAILABLE)");

    private static ContractOperation assistantOperation() {
        return new ContractOperation("Assistant", false, List.of("200", "400", "401", "429", "503"),
                List.of("VALIDATION_ERROR", "UNAUTHORIZED", "TOO_MANY_REQUESTS", "ASSISTANT_UNAVAILABLE"));
    }

    @Bean
    OpenAPI liveAuctionsOpenApi(ObjectProvider<BuildProperties> build) {
        BuildProperties properties = build.getIfAvailable();
        String version = properties == null ? "dev" : properties.getVersion();
        return new OpenAPI()
                .info(new Info()
                        .title("Live Auctions API")
                        .version(version)
                        .description("REST contract of the auction platform (docs/api/openapi.yaml). Sign in with "
                                + "POST /api/auth/login, then use \"Authorize\" with the returned token. Each error "
                                + "status lists its codes as examples; any operation can also answer 500 "
                                + "INTERNAL_ERROR. Health check: GET /actuator/health, outside /api. Realtime: "
                                + "STOMP at /ws, described in docs/api/asyncapi.yaml."))
                // Relative server: "Try it out" calls the API on the same origin as the page, through the
                // same load balancer or Nginx, whatever host name and scheme they use.
                .servers(List.of(new Server().url("/")))
                .components(new Components()
                        .addSecuritySchemes(BEARER_AUTH, bearerToken())
                        .addSecuritySchemes(STAFF_AUTH, bearerToken()))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH));
    }

    private static SecurityScheme bearerToken() {
        return new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT");
    }

    /** Applies CONTRACT: tag, no token for public operations, and the documented status codes. */
    @Bean
    OpenApiCustomizer contractOfEachOperation() {
        return openApi -> {
            if (openApi.getPaths() == null) {
                return;
            }
            Map<String, Schema> apiError = ModelConverters.getInstance()
                    .readAllAsResolvedSchema(ApiError.class).referencedSchemas;
            apiError.forEach(openApi.getComponents()::addSchemas);

            openApi.getPaths().forEach((path, item) -> item.readOperationsMap().forEach((method, operation) -> {
                ContractOperation contract = CONTRACT.get(method.name() + " " + path);
                if (contract != null) {
                    apply(contract, operation);
                }
            }));
        };
    }

    private static void apply(ContractOperation contract, Operation operation) {
        operation.setTags(List.of(contract.tag()));
        if (contract.isPublic()) {
            // An empty list overrides the global bearerAuth: Swagger UI sends no token here.
            operation.setSecurity(List.of());
        } else if (STAFF.equals(contract.tag())) {
            operation.setSecurity(List.of(new SecurityRequirement().addList(STAFF_AUTH)));
        }
        Content success = operation.getResponses().entrySet().stream()
                .filter(response -> response.getKey().startsWith("2"))
                .map(response -> response.getValue().getContent())
                .filter(content -> content != null && !content.isEmpty())
                .findFirst()
                .orElse(null);
        ApiResponses responses = new ApiResponses();
        for (String status : contract.statuses()) {
            boolean isSuccess = status.startsWith("2");
            responses.addApiResponse(status, new ApiResponse()
                    .description(DESCRIPTIONS.get(status))
                    .content(isSuccess ? success : errorContent(contract, status)));
        }
        operation.setResponses(responses);
    }

    /** The ApiError schema, with one example for each error code of the operation that has this status. */
    private static Content errorContent(ContractOperation contract, String status) {
        MediaType json = new MediaType().schema(new Schema<>().$ref("#/components/schemas/ApiError"));
        for (String code : contract.errors()) {
            ErrorExample error = ERRORS.get(code);
            if (error.status().equals(status)) {
                Map<String, Object> value = new LinkedHashMap<>();
                value.put("code", code);
                value.put("message", error.message());
                if (!error.params().isEmpty()) {
                    value.put("params", error.params());
                }
                json.addExamples(code, new Example().value(value));
            }
        }
        return new Content().addMediaType("application/json", json);
    }

    /** The documented URL, /api/docs, opens Swagger UI. Only registered while the docs are on. */
    @Bean
    @ConditionalOnProperty(name = "app.docs.enabled", havingValue = "true")
    WebMvcConfigurer docsEntryPage() {
        return new WebMvcConfigurer() {
            @Override
            public void addViewControllers(ViewControllerRegistry registry) {
                registry.addRedirectViewController("/api/docs", SWAGGER_UI);
            }
        };
    }
}
