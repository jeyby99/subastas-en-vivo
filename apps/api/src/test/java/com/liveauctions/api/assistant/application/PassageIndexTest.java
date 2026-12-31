package com.liveauctions.api.assistant.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.assistant.application.port.out.Embeddings;
import com.liveauctions.api.assistant.application.port.out.VectorStore;
import com.liveauctions.api.assistant.domain.Passage;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class PassageIndexTest {

    private final List<Integer> calls = new ArrayList<>();
    private final Map<String, String> saved = new TreeMap<>();
    private String model = "model-1";
    private final PassageIndex index = new PassageIndex("rules", new CountingEmbeddings(), new MemoryStore());

    @Test
    void itAsksTheProviderOnlyForWhatChanged() {
        index.replaceWith(List.of(passage("a", "one"), passage("b", "two")));
        index.replaceWith(List.of(passage("a", "one"), passage("b", "two")));
        assertThat(calls).containsExactly(2);

        index.replaceWith(List.of(passage("a", "one"), passage("b", "changed"), passage("c", "new")));
        assertThat(calls).containsExactly(2, 2);
        assertThat(saved).containsOnlyKeys("a", "b", "c");
    }

    @Test
    void itForgetsWhatIsNoLongerThere() {
        index.replaceWith(List.of(passage("a", "one"), passage("b", "two")));

        index.replaceWith(List.of(passage("b", "two")));

        assertThat(saved).containsOnlyKeys("b");
        assertThat(calls).containsExactly(2);
    }

    /** The numbers of two models cannot be compared. */
    @Test
    void anotherModelBuildsEverythingAgain() {
        index.replaceWith(List.of(passage("a", "one")));
        model = "model-2";

        index.replaceWith(List.of(passage("a", "one")));

        assertThat(calls).containsExactly(1, 1);
    }

    @Test
    void itSendsAHundredTextsAtMostInEachCall() {
        index.replaceWith(IntStream.range(0, 230).mapToObj(i -> passage("p" + i, "text " + i)).toList());

        assertThat(calls).containsExactly(100, 100, 30);
        assertThat(saved).hasSize(230);
    }

    private static Passage passage(String id, String text) {
        return new Passage(id, "Title", text);
    }

    private class CountingEmbeddings implements Embeddings {
        @Override
        public String model() {
            return model;
        }

        @Override
        public List<float[]> ofPassages(List<Passage> passages) {
            calls.add(passages.size());
            return passages.stream().map(passage -> new float[] {1}).toList();
        }

        @Override
        public float[] ofSearch(String text) {
            throw new UnsupportedOperationException();
        }

        @Override
        public float[] ofQuestion(String text) {
            throw new UnsupportedOperationException();
        }
    }

    private class MemoryStore implements VectorStore {
        @Override
        public Map<String, String> fingerprints(String collection) {
            return Map.copyOf(saved);
        }

        @Override
        public void save(String collection, List<Entry> entries) {
            entries.forEach(entry -> saved.put(entry.id(), entry.fingerprint()));
        }

        @Override
        public void remove(String collection, Collection<String> ids) {
            saved.keySet().removeAll(ids);
        }

        @Override
        public List<Match> closest(String collection, Collection<String> among, float[] meaning, int limit) {
            throw new UnsupportedOperationException();
        }
    }
}
