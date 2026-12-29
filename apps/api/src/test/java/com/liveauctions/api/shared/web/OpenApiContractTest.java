package com.liveauctions.api.shared.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.shared.security.DocsEnabledTest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.yaml.snakeyaml.Yaml;

/**
 * GPW-132, criterion 2: the document generated from the controllers matches the hand-written
 * contract, docs/api/openapi.yaml. If a controller or the contract changes alone, this test fails.
 * Schema names differ on purpose (AuctionResponse in Java, Auction in the contract); their fields
 * must be the same. GPW-225 adds the error codes: each error status shows the same codes as the
 * contract, and the codes that the code can return are the ErrorCode enum of the contract.
 */
@SpringBootTest(properties = {
        "app.docs.enabled=true",
        "app.docs.user=" + DocsEnabledTest.USER,
        "app.docs.password=" + DocsEnabledTest.PASSWORD})
@Import(TestcontainersConfiguration.class)
class OpenApiContractTest {

    private static final Path CONTRACT_FILE = Path.of("..", "..", "docs", "api", "openapi.yaml");
    private static final Set<String> METHODS = Set.of("get", "post", "put", "patch", "delete");
    private static final Path MAIN_SOURCES = Path.of("src", "main", "java");
    /** The code of an error answer: ApiError.of("X", ...), new ApiError("X", ...) or writeError(response, status, "X", ...). */
    private static final Pattern ERROR_CODE =
            Pattern.compile("(?:ApiError\\.of\\(|new ApiError\\(|writeError\\([^,()]+,[^,()]+,)\\s*\"([A-Z_]+)\"");

    @Autowired
    private WebApplicationContext context;

    private Map<String, Object> contract;
    private Map<String, Object> generated;

    @BeforeEach
    void load() throws Exception {
        contract = new Yaml().load(Files.readString(CONTRACT_FILE));
        String json = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build()
                .perform(get("/api/docs/openapi.json").with(httpBasic(DocsEnabledTest.USER, DocsEnabledTest.PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        generated = new Yaml().load(json); // JSON is valid YAML
    }

    @Test
    void everyOperationOfTheContractIsGeneratedAndNoOther() {
        Set<String> inContract = operations(contract);

        assertThat(operations(generated)).isEqualTo(inContract);
        assertThat(new TreeSet<>(OpenApiConfiguration.CONTRACT.keySet())).isEqualTo(inContract);
    }

    /** GPW-80, criterion 5: an accepted bid is a record, so nobody can change it or delete it. */
    @Test
    void noOperationChangesOrDeletesABid() {
        assertThat(operations(generated)).filteredOn(operation -> operation.contains("/bids"))
                .containsExactlyInAnyOrder("GET /api/auctions/{id}/bids", "POST /api/auctions/{id}/bids");
    }

    @Test
    void eachOperationHasTheSameStatusCodesSecurityAndTag() {
        for (String key : operations(contract)) {
            Map<String, Object> expected = operation(contract, key);
            Map<String, Object> actual = operation(generated, key);

            assertThat(statuses(actual)).as(key + " status codes").isEqualTo(statuses(expected));
            assertThat(isPublic(actual)).as(key + " needs no token").isEqualTo(isPublic(expected));
            assertThat(actual.get("tags")).as(key + " tag").isEqualTo(expected.get("tags"));
        }
    }

    @Test
    void requestAndResponseBodiesHaveTheSameFields() {
        for (String key : operations(contract)) {
            Map<String, Object> expected = operation(contract, key);
            Map<String, Object> actual = operation(generated, key);

            assertThat(fields(generated, requestSchema(actual))).as(key + " request body")
                    .isEqualTo(fields(contract, requestSchema(expected)));
            for (String status : statuses(expected)) {
                if (status.startsWith("2")) {
                    assertThat(fields(generated, responseSchema(actual, status))).as(key + " " + status + " body")
                            .isEqualTo(fields(contract, responseSchema(expected, status)));
                }
            }
        }
    }

    @Test
    void eachErrorStatusShowsTheErrorCodesOfTheContractAsExamples() {
        for (String key : operations(contract)) {
            Map<String, Object> expected = operation(contract, key);
            Map<String, Object> actual = operation(generated, key);

            for (String status : statuses(expected)) {
                if (!status.startsWith("2")) {
                    Set<String> codes = errorCodes(contract, expected, status);
                    assertThat(codes).as(key + " " + status + " has an example in the contract").isNotEmpty();
                    assertThat(errorCodes(generated, actual, status)).as(key + " " + status + " error codes")
                            .isEqualTo(codes);
                }
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void theErrorCodesThatTheCodeReturnsAreTheErrorCodeEnumOfTheContract() throws IOException {
        Set<String> inContract = new TreeSet<>((List<String>) map(map(map(contract, "components"), "schemas"),
                "ErrorCode").get("enum"));
        Set<String> inCode = new TreeSet<>();
        try (Stream<Path> files = Files.walk(MAIN_SOURCES)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                Matcher matcher = ERROR_CODE.matcher(Files.readString(file));
                while (matcher.find()) {
                    inCode.add(matcher.group(1));
                }
            }
        }

        assertThat(inCode).as("error codes in " + MAIN_SOURCES).isEqualTo(inContract);
        assertThat(inContract).containsAll(OpenApiConfiguration.ERRORS.keySet());
    }

    /** Codes of the example or examples of one response, following a $ref to components/responses. */
    @SuppressWarnings("unchecked")
    private static Set<String> errorCodes(Map<String, Object> document, Map<String, Object> operation, String status) {
        Map<?, ?> responses = (Map<?, ?>) operation.get("responses");
        Map<String, Object> response = (Map<String, Object>) (responses.containsKey(status)
                ? responses.get(status) : responses.get(Integer.valueOf(status)));
        if (response.get("$ref") instanceof String ref) {
            response = map(map(map(document, "components"), "responses"), ref.substring(ref.lastIndexOf('/') + 1));
        }
        Map<String, Object> json = map(map(response, "content"), "application/json");
        Set<String> codes = new TreeSet<>();
        if (json == null) {
            return codes;
        }
        Map<String, Object> example = map(json, "example");
        if (example != null) {
            codes.add((String) example.get("code"));
        }
        Map<String, Object> examples = map(json, "examples");
        if (examples != null) {
            examples.values().forEach(named -> codes.add((String) map((Map<String, Object>) named, "value").get("code")));
        }
        return codes;
    }

    @SuppressWarnings("unchecked")
    private static Set<String> operations(Map<String, Object> document) {
        Set<String> keys = new TreeSet<>();
        map(document, "paths").forEach((path, item) -> ((Map<String, Object>) item).keySet().stream()
                .filter(METHODS::contains)
                .forEach(method -> keys.add(method.toUpperCase() + " " + path)));
        return keys;
    }

    private static Map<String, Object> operation(Map<String, Object> document, String key) {
        String[] parts = key.split(" ", 2);
        return map(map(map(document, "paths"), parts[1]), parts[0].toLowerCase());
    }

    /** Status codes as text: YAML reads an unquoted 201 as a number, JSON always has "201". */
    private static Set<String> statuses(Map<String, Object> operation) {
        Set<String> codes = new TreeSet<>();
        ((Map<?, ?>) operation.get("responses")).keySet().forEach(code -> codes.add(String.valueOf(code)));
        return codes;
    }

    /** Public operations override the global bearerAuth with an empty list. */
    private static boolean isPublic(Map<String, Object> operation) {
        return List.of().equals(operation.get("security"));
    }

    private static Map<String, Object> requestSchema(Map<String, Object> operation) {
        Map<String, Object> body = map(operation, "requestBody");
        return body == null ? null : jsonSchema(map(body, "content"));
    }

    private static Map<String, Object> responseSchema(Map<String, Object> operation, String status) {
        Map<?, ?> responses = (Map<?, ?>) operation.get("responses");
        Object response = responses.containsKey(status) ? responses.get(status) : responses.get(Integer.valueOf(status));
        @SuppressWarnings("unchecked")
        Map<String, Object> content = map((Map<String, Object>) response, "content");
        return content == null ? null : jsonSchema(content);
    }

    private static Map<String, Object> jsonSchema(Map<String, Object> content) {
        return map(map(content, "application/json"), "schema");
    }

    /** Field names of the schema, following one $ref and the items of an array. */
    private static Set<String> fields(Map<String, Object> document, Map<String, Object> schema) {
        if (schema == null) {
            return Set.of();
        }
        if ("array".equals(schema.get("type"))) {
            return fields(document, map(schema, "items"));
        }
        if (schema.get("$ref") instanceof String ref) {
            String name = ref.substring(ref.lastIndexOf('/') + 1);
            return fields(document, map(map(map(document, "components"), "schemas"), name));
        }
        Map<String, Object> properties = map(schema, "properties");
        return properties == null ? Set.of() : new TreeSet<>(properties.keySet());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Map<String, Object> parent, String key) {
        return parent == null ? null : (Map<String, Object>) parent.get(key);
    }
}
