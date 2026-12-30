package com.liveauctions.api.auction.adapter.out.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.liveauctions.api.auction.domain.AuditEvent;
import com.mongodb.MongoException;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoCollection;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** GPW-149: what the trail does with MongoDB working, frozen and stopped. */
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class MongoAuditTrailTest {

    @Container
    private static final GenericContainer<?> MONGO = new GenericContainer<>("mongo:8.0").withExposedPorts(27017);

    private MongoClient reader;
    private MongoCollection<Document> saved;
    private MongoAuditTrail trail;

    @BeforeEach
    void setUp() {
        String server = "mongodb://" + MONGO.getHost() + ":" + MONGO.getMappedPort(27017);
        String database = "test_" + UUID.randomUUID().toString().substring(0, 8);
        reader = MongoClients.create(server);
        saved = reader.getDatabase(database).getCollection("audit_events");
        trail = new MongoAuditTrail(server + "/" + database);
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        trail.close();
        reader.close();
    }

    @Test
    void theSameEventFromTwoInstancesIsKeptOnceAndTheFirstOneStays() throws InterruptedException {
        AuditEvent first = event("same", 1);
        try (MongoAuditTrail other = new MongoAuditTrail("mongodb://" + MONGO.getHost() + ":"
                + MONGO.getMappedPort(27017) + "/" + saved.getNamespace().getDatabaseName())) {
            trail.add(first);
            await().until(() -> saved.countDocuments() == 1);
            other.add(event("same", 2));
            other.add(event("next", 3));
            await().until(() -> saved.countDocuments() == 2);
        }

        assertThat(saved.find(new Document("_id", "same")).first()).containsEntry("version", 1L);
        assertThat(saved.listIndexes().map(index -> index.get("key", Document.class).keySet().toString())
                .into(new ArrayList<>())).contains("[auctionId, at, version, _id]");
    }

    @Test
    void aFrozenMongoDbMakesNobodyWaitAndTheLogSaysItOnce(CapturedOutput log) {
        trail.add(event("before", 1));
        await().until(() -> saved.countDocuments() == 1);
        int tooMany = MongoAuditTrail.QUEUE_SIZE + 500;

        MONGO.getDockerClient().pauseContainerCmd(MONGO.getContainerId()).exec();
        try {
            long start = System.nanoTime();
            for (int i = 0; i < tooMany; i++) {
                trail.add(event("event-" + i, i));
            }
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(1));
            // The first event waits for its two seconds, and then it is lost too.
            await().pollDelay(MongoAuditTrail.PATIENCE.plusSeconds(1)).until(() -> true);
        } finally {
            MONGO.getDockerClient().unpauseContainerCmd(MONGO.getContainerId()).exec();
        }

        // The ones in the queue are written when MongoDB comes back; the others are lost.
        await().atMost(Duration.ofSeconds(20)).until(() -> log.getOut().contains("The audit trail works again"));
        await().atMost(Duration.ofSeconds(20)).until(() ->
                saved.countDocuments(new Document("_id", "event-" + (MongoAuditTrail.QUEUE_SIZE - 1))) == 1);
        assertThat(saved.countDocuments()).isLessThan(tooMany);
        assertThat(log.getOut()).containsOnlyOnce("The audit trail is losing events")
                .containsPattern("The audit trail works again\\. Events lost: \\d{3}");
    }

    @Test
    void aReadWithMongoDbStoppedFailsSoonInsteadOfLookingEmpty() throws InterruptedException {
        try (MongoAuditTrail unreachable = new MongoAuditTrail("mongodb://localhost:1/live_auctions")) {
            long start = System.nanoTime();
            assertThatThrownBy(() -> unreachable.read(UUID.randomUUID())).isInstanceOf(MongoException.class);
            assertThat(Duration.ofNanos(System.nanoTime() - start))
                    .isLessThan(MongoAuditTrail.PATIENCE.plusSeconds(1));
        }
    }

    @Test
    void aWrongAddressDoesNotShowItsPassword() {
        assertThatThrownBy(() -> new MongoAuditTrail("mongo://user:secret-password@host"))
                .hasMessageContaining("APP_MONGODB_URI").hasNoCause()
                .hasMessageNotContaining("secret-password");
    }

    private static AuditEvent event(String id, long version) {
        return new AuditEvent(id, UUID.randomUUID(), AuditEvent.Type.BID_ACCEPTED, Instant.now(), version,
                Map.of("amount", "125.00"));
    }
}
