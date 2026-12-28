package com.liveauctions.api.auction.adapter.out.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.auction.domain.Winner;
import java.lang.reflect.RecordComponent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * GPW-225: the realtime contract (docs/api/asyncapi.yaml, with the payload schemas of openapi.yaml)
 * matches what the server sends. If a topic or a field of an event changes alone, this test fails.
 */
class RealtimeContractTest {

    private static final Path API_DOCS = Path.of("..", "..", "docs", "api");

    private Map<String, Object> asyncApi;
    private Map<String, Object> schemas;

    @BeforeEach
    void load() throws Exception {
        asyncApi = new Yaml().load(Files.readString(API_DOCS.resolve("asyncapi.yaml")));
        Map<String, Object> openApi = new Yaml().load(Files.readString(API_DOCS.resolve("openapi.yaml")));
        schemas = map(map(openApi, "components"), "schemas");
    }

    @Test
    void theChannelsAreTheTopicsTheServerPublishesTo() throws Exception {
        Set<String> addresses = map(asyncApi, "channels").values().stream()
                .map(channel -> (String) cast(channel).get("address"))
                .collect(Collectors.toCollection(TreeSet::new));
        String publisher = Files.readString(Path.of("src", "main", "java", "com", "liveauctions", "api", "auction",
                "adapter", "out", "realtime", "StompAuctionEvents.java"));

        assertThat(addresses).containsExactlyInAnyOrder("/topic/auctions/{auctionId}/price",
                "/topic/auctions/{auctionId}/bids", "/topic/auctions/{auctionId}/status");
        for (String suffix : List.of("/price\"", "/bids\"", "/status\"")) {
            assertThat(publisher).as("StompAuctionEvents sends to " + suffix).contains(suffix);
        }
    }

    @Test
    void eachMessageCarriesItsOpenApiSchema() {
        Map<String, Object> messages = map(map(asyncApi, "components"), "messages");

        assertThat(schemaOf(messages, "priceEvent")).isEqualTo("PriceEvent");
        assertThat(schemaOf(messages, "bidEvent")).isEqualTo("BidEvent");
        assertThat(schemaOf(messages, "statusEvent")).isEqualTo("StatusEvent");
    }

    @Test
    void theEventsHaveTheFieldsOfTheirSchemas() {
        assertThat(components(PriceEvent.class)).isEqualTo(fields("PriceEvent"));
        assertThat(components(BidEvent.class)).isEqualTo(fields("BidEvent"));
        assertThat(components(BidEvent.BidPayload.class)).isEqualTo(fields("Bid"));
        assertThat(components(StatusEvent.class)).isEqualTo(fields("StatusEvent"));
        assertThat(components(Winner.class)).isEqualTo(fields("Winner"));
    }

    private String schemaOf(Map<String, Object> messages, String message) {
        String ref = (String) map(map(map(messages, message), "payload"), "schema").get("$ref");
        assertThat(ref).as(message + " payload").startsWith("openapi.yaml#/components/schemas/");
        return ref.substring(ref.lastIndexOf('/') + 1);
    }

    private Set<String> fields(String schema) {
        return new TreeSet<>(map(map(schemas, schema), "properties").keySet());
    }

    private static Set<String> components(Class<? extends Record> type) {
        return Arrays.stream(type.getRecordComponents()).map(RecordComponent::getName)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Object value) {
        return (Map<String, Object>) value;
    }

    private static Map<String, Object> map(Map<String, Object> parent, String key) {
        return parent == null ? null : cast(parent.get(key));
    }
}
