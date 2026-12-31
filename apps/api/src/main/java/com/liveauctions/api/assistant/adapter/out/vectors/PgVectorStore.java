package com.liveauctions.api.assistant.adapter.out.vectors;

import com.liveauctions.api.assistant.application.port.out.VectorStore;
import com.liveauctions.api.assistant.domain.AssistantUnavailableException;
import com.liveauctions.api.shared.assistant.ConditionalOnAssistant;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * PostgreSQL with pgvector (GPW-153). It has its own database, because the one of the auctions runs on an image
 * without that extension.
 *
 * <p>The connections are private to this class on purpose. As a {@code DataSource} bean they would replace the one
 * of the auctions, and a stopped vector database would turn {@code /actuator/health} DOWN.
 */
@Component
@ConditionalOnAssistant
class PgVectorStore implements VectorStore, AutoCloseable {

    private static final int TO_CONNECT_SECONDS = 2;
    private static final int TO_ANSWER_SECONDS = 4;

    private final HikariDataSource connections;
    private final JdbcTemplate jdbc;
    private volatile boolean migrated;

    PgVectorStore(@Value("${app.vector-datasource.url}") String url) {
        HikariConfig config = new HikariConfig();
        config.setPoolName("vectors");
        config.setJdbcUrl(url);
        config.setMaximumPoolSize(3);
        config.setMinimumIdle(0);
        config.setInitializationFailTimeout(-1); // the API starts also when this database is down
        config.setConnectionTimeout(TO_CONNECT_SECONDS * 1_000L);
        config.setValidationTimeout(TO_CONNECT_SECONDS * 500L);
        // As text: the driver of PostgreSQL ignores a property that is a number, and then it waits for ever.
        config.addDataSourceProperty("connectTimeout", String.valueOf(TO_CONNECT_SECONDS));
        config.addDataSourceProperty("socketTimeout", String.valueOf(TO_ANSWER_SECONDS));
        connections = new HikariDataSource(config);
        jdbc = new JdbcTemplate(connections);
    }

    @Override
    public Map<String, String> fingerprints(String collection) {
        return ask(db -> {
            Map<String, String> saved = new HashMap<>();
            db.query("select id, fingerprint from vectors where collection = ?",
                    row -> {
                        saved.put(row.getString("id"), row.getString("fingerprint"));
                    }, collection);
            return saved;
        });
    }

    @Override
    public void save(String collection, List<Entry> entries) {
        ask(db -> db.batchUpdate("""
                        insert into vectors (collection, id, fingerprint, embedding) values (?, ?, ?, ?::vector)
                        on conflict (collection, id)
                        do update set fingerprint = excluded.fingerprint, embedding = excluded.embedding
                        """,
                entries.stream().map(entry -> new Object[] {
                        collection, entry.id(), entry.fingerprint(), text(entry.embedding())}).toList()));
    }

    @Override
    public void remove(String collection, Collection<String> ids) {
        ask(db -> db.update("delete from vectors where collection = ? and id = any(?)",
                collection, ids.toArray(String[]::new)));
    }

    /** It compares all of them, with no approximate index: with hundreds of rows that is exact and fast. */
    @Override
    public List<Match> closest(String collection, Collection<String> among, float[] meaning, int limit) {
        return ask(db -> db.query("""
                        select id, embedding <=> ?::vector as distance
                        from vectors
                        where collection = ? and id = any(?)
                        order by distance, id
                        limit ?
                        """,
                (row, number) -> new Match(row.getString("id"), row.getDouble("distance")),
                text(meaning), collection, among.toArray(String[]::new), limit));
    }

    /** The first use creates the table: when the API starts, this database can still be down. */
    private <T> T ask(Function<JdbcTemplate, T> query) {
        try {
            if (!migrated) {
                Flyway.configure().dataSource(connections).locations("classpath:db/vectors").load().migrate();
                migrated = true;
            }
            return query.apply(jdbc);
        } catch (DataAccessException | FlywayException e) {
            // Without the message of the cause: it can have the address, which carries the password.
            throw new AssistantUnavailableException(
                    "the vector database did not answer (" + e.getClass().getSimpleName() + ")", e);
        }
    }

    /** The text form of pgvector: [0.1,0.2]. */
    private static String text(float[] numbers) {
        StringBuilder text = new StringBuilder("[");
        for (int i = 0; i < numbers.length; i++) {
            text.append(i == 0 ? "" : ",").append(numbers[i]);
        }
        return text.append(']').toString();
    }

    @Override
    public void close() {
        connections.close();
    }
}
