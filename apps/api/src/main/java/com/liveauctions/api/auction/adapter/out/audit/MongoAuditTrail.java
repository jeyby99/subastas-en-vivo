package com.liveauctions.api.auction.adapter.out.audit;

import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Indexes.ascending;

import com.liveauctions.api.auction.application.port.out.AuditTrail;
import com.liveauctions.api.auction.domain.AuditEvent;
import com.liveauctions.api.shared.mongodb.ConditionalOnMongoDb;
import com.mongodb.ConnectionString;
import com.mongodb.ErrorCategory;
import com.mongodb.MongoClientSettings;
import com.mongodb.MongoWriteException;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoCollection;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The audit trail in MongoDB: one document per event (GPW-149). One thread writes them from a queue, so a bid
 * never waits for MongoDB. When it does not answer, or the queue is full, the events are lost and the log says
 * how many.
 *
 * <p>The client is private to this class on purpose: as a bean it would be part of {@code /actuator/health}.
 */
@Component
@ConditionalOnMongoDb
class MongoAuditTrail implements AuditTrail, AutoCloseable {

    static final int QUEUE_SIZE = 1_000;
    /** For a complete operation, also when it has to connect first. */
    static final Duration PATIENCE = Duration.ofSeconds(2);

    private static final Logger log = LoggerFactory.getLogger(MongoAuditTrail.class);

    private final MongoClient client;
    private final MongoCollection<Document> events;
    private final ThreadPoolExecutor writer;
    private final AtomicLong lost = new AtomicLong();
    /** Only the writer thread uses it. */
    private boolean indexed;

    MongoAuditTrail(@Value("${app.mongodb.uri}") String uri) {
        ConnectionString address = address(uri);
        client = MongoClients.create(MongoClientSettings.builder().applyConnectionString(address)
                .timeout(PATIENCE.toMillis(), TimeUnit.MILLISECONDS).build());
        String database = address.getDatabase() == null ? "live_auctions" : address.getDatabase();
        events = client.getDatabase(database).getCollection("audit_events");
        writer = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(QUEUE_SIZE),
                work -> new Thread(work, "audit-trail"), (work, pool) -> lose("the queue is full"));
    }

    @Override
    public void add(AuditEvent event) {
        writer.execute(() -> write(event));
    }

    @Override
    public List<AuditEvent> read(UUID auctionId) {
        return events.find(eq("auctionId", auctionId.toString())).sort(ascending("at", "version", "_id"))
                .map(MongoAuditTrail::event).into(new ArrayList<>());
    }

    private void write(AuditEvent event) {
        try {
            if (!indexed) {
                events.createIndex(ascending("auctionId", "at", "version", "_id"));
                indexed = true;
            }
            events.insertOne(document(event));
        } catch (RuntimeException e) {
            if (!isAlreadyThere(e)) {
                lose(e.toString());
                return;
            }
        }
        long before = lost.getAndSet(0);
        if (before > 0) {
            log.warn("The audit trail works again. Events lost: {}", before);
        }
    }

    /** The first one stays: another instance, or the same moment told twice. */
    private static boolean isAlreadyThere(RuntimeException e) {
        return e instanceof MongoWriteException failure
                && failure.getError().getCategory() == ErrorCategory.DUPLICATE_KEY;
    }

    /** One line when it starts to fail and one when it works again: the log must not get one for each bid. */
    private void lose(String reason) {
        if (lost.getAndIncrement() == 0) {
            log.warn("The audit trail is losing events. PostgreSQL still has everything. Reason: {}", reason);
        }
    }

    private static Document document(AuditEvent event) {
        return new Document("_id", event.id())
                .append("auctionId", event.auctionId().toString())
                .append("type", event.type().name())
                .append("at", Date.from(event.at()))
                .append("version", event.version())
                .append("detail", new Document(new TreeMap<>(event.detail())));
    }

    private static AuditEvent event(Document saved) {
        Map<String, String> detail = new TreeMap<>();
        saved.get("detail", Document.class).forEach((name, value) -> detail.put(name, (String) value));
        return new AuditEvent(saved.getString("_id"), UUID.fromString(saved.getString("auctionId")),
                AuditEvent.Type.valueOf(saved.getString("type")), saved.getDate("at").toInstant(),
                saved.getLong("version"), detail);
    }

    private static ConnectionString address(String uri) {
        try {
            return new ConnectionString(uri);
        } catch (IllegalArgumentException e) {
            // Without the cause: its message can have a part of the address, which can carry a password.
            throw new IllegalStateException("APP_MONGODB_URI must look like mongodb://host:27017/live_auctions");
        }
    }

    /** Lets the events on their way finish. */
    @Override
    public void close() throws InterruptedException {
        writer.shutdown();
        if (!writer.awaitTermination(5, TimeUnit.SECONDS)) {
            log.warn("The API stops with {} events of the audit trail not written", writer.shutdownNow().size());
        }
        client.close();
    }
}
