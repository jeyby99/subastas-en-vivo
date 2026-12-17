package com.liveauctions.api.shared.web;

import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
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

    /** Swagger UI page; springdoc serves its files under /api/docs/swagger-ui/ (application.properties). */
    static final String SWAGGER_UI = "/api/docs/swagger-ui/index.html";

    /** What docs/api/openapi.yaml says about one operation. OpenApiContractTest keeps both in step. */
    record ContractOperation(String tag, boolean isPublic, List<String> statuses) {
    }

    /** Key: "METHOD path", as in docs/api/openapi.yaml. */
    static final Map<String, ContractOperation> CONTRACT = Map.of(
            "POST /api/auth/register", new ContractOperation("Auth", true, List.of("201", "400", "409")),
            "POST /api/auth/login", new ContractOperation("Auth", true, List.of("200", "400", "401", "429")),
            "GET /api/auth/me", new ContractOperation("Auth", false, List.of("200", "401")),
            "GET /api/auctions", new ContractOperation("Auctions", true, List.of("200", "400")),
            "POST /api/auctions", new ContractOperation("Auctions", false, List.of("201", "400", "401", "403")),
            "GET /api/auctions/{id}", new ContractOperation("Auctions", true, List.of("200", "404")),
            "GET /api/auctions/{id}/bids", new ContractOperation("Bids", true, List.of("200", "404")),
            "POST /api/auctions/{id}/bids", new ContractOperation("Bids", false,
                    List.of("201", "200", "400", "401", "403", "404", "409")),
            // Called by Stripe, not by the apps; its Stripe-Signature replaces the JWT (GPW-133).
            "POST /api/webhooks/stripe", new ContractOperation("Payments", true, List.of("200", "400")));

    private static final Map<String, String> DESCRIPTIONS = Map.of(
            "200", "OK",
            "201", "Created",
            "400", "The request is not valid (VALIDATION_ERROR)",
            "401", "No valid token, or wrong e-mail or password",
            "403", "The user's role cannot do this",
            "404", "The auction does not exist",
            "409", "Conflicts with the current state, e.g. EMAIL_TAKEN, AUCTION_CLOSED or BID_TOO_LOW",
            "429", "Too many failed sign-ins; try again later");

    @Bean
    OpenAPI liveAuctionsOpenApi(ObjectProvider<BuildProperties> build) {
        BuildProperties properties = build.getIfAvailable();
        String version = properties == null ? "dev" : properties.getVersion();
        return new OpenAPI()
                .info(new Info()
                        .title("Live Auctions API")
                        .version(version)
                        .description("REST contract of the auction platform (docs/api/openapi.yaml). Sign in with "
                                + "POST /api/auth/login, then use \"Authorize\" with the returned token."))
                // Relative server: "Try it out" calls the API on the same origin as the page, through the
                // same load balancer or Nginx, whatever host name and scheme they use.
                .servers(List.of(new Server().url("/")))
                .components(new Components().addSecuritySchemes(BEARER_AUTH, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH));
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
        }
        Content success = operation.getResponses().entrySet().stream()
                .filter(response -> response.getKey().startsWith("2"))
                .map(response -> response.getValue().getContent())
                .filter(content -> content != null && !content.isEmpty())
                .findFirst()
                .orElse(null);
        Content error = new Content().addMediaType("application/json",
                new MediaType().schema(new Schema<>().$ref("#/components/schemas/ApiError")));

        ApiResponses responses = new ApiResponses();
        for (String status : contract.statuses()) {
            boolean isSuccess = status.startsWith("2");
            responses.addApiResponse(status, new ApiResponse()
                    .description(DESCRIPTIONS.get(status))
                    .content(isSuccess ? success : error));
        }
        operation.setResponses(responses);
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
