package com.liveauctions.api.assistant.application.port.out;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** The vector database. Every method throws AssistantUnavailableException when it does not answer. */
public interface VectorStore {

    /** The fingerprint says from which text and model the embedding comes. */
    record Entry(String id, String fingerprint, float[] embedding) {
    }

    /** The distance goes from 0, the same meaning, to 2. */
    record Match(String id, double distance) {
    }

    /** The id and the fingerprint of everything in the collection. */
    Map<String, String> fingerprints(String collection);

    void save(String collection, List<Entry> entries);

    void remove(String collection, Collection<String> ids);

    /** The closest first, only among these ids. */
    List<Match> closest(String collection, Collection<String> among, float[] meaning, int limit);
}
