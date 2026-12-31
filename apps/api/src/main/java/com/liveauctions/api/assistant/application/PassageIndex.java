package com.liveauctions.api.assistant.application;

import com.liveauctions.api.assistant.application.port.out.Embeddings;
import com.liveauctions.api.assistant.application.port.out.VectorStore;
import com.liveauctions.api.assistant.application.port.out.VectorStore.Entry;
import com.liveauctions.api.assistant.application.port.out.VectorStore.Match;
import com.liveauctions.api.assistant.domain.Passage;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One collection of the vector database (GPW-153). It is a copy of texts that live somewhere else, so it can
 * be built again at any time.
 */
public class PassageIndex {

    /** The most that the provider accepts in one call. */
    static final int BATCH = 100;

    private final String collection;
    private final Embeddings embeddings;
    private final VectorStore vectors;

    public PassageIndex(String collection, Embeddings embeddings, VectorStore vectors) {
        this.collection = collection;
        this.embeddings = embeddings;
        this.vectors = vectors;
    }

    /** Leaves the collection with exactly these passages. It only asks the provider for the new ones. */
    public void replaceWith(Collection<Passage> passages) {
        Map<String, String> saved = vectors.fingerprints(collection);
        Set<String> gone = new HashSet<>(saved.keySet());
        List<Passage> missing = new ArrayList<>();
        for (Passage passage : passages) {
            gone.remove(passage.id());
            if (!fingerprint(passage).equals(saved.get(passage.id()))) {
                missing.add(passage);
            }
        }
        if (!gone.isEmpty()) {
            vectors.remove(collection, gone);
        }
        add(missing);
    }

    public void add(List<Passage> passages) {
        for (int from = 0; from < passages.size(); from += BATCH) {
            List<Passage> batch = passages.subList(from, Math.min(from + BATCH, passages.size()));
            List<float[]> meanings = embeddings.ofPassages(batch);
            List<Entry> entries = new ArrayList<>();
            for (int i = 0; i < batch.size(); i++) {
                entries.add(new Entry(batch.get(i).id(), fingerprint(batch.get(i)), meanings.get(i)));
            }
            vectors.save(collection, entries);
        }
    }

    public void remove(String id) {
        vectors.remove(collection, Set.of(id));
    }

    public List<Match> closest(Collection<String> among, float[] meaning, int limit) {
        return vectors.closest(collection, among, meaning, limit);
    }

    private String fingerprint(Passage passage) {
        String source = String.join("\n", embeddings.model(), passage.title(), passage.text());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(source.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java runtime has SHA-256", e);
        }
    }
}
