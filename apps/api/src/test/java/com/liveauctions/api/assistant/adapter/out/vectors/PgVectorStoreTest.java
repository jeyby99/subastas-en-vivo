package com.liveauctions.api.assistant.adapter.out.vectors;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.liveauctions.api.assistant.domain.AssistantUnavailableException;
import org.junit.jupiter.api.Test;

class PgVectorStoreTest {

    /** The address has the password, and the message goes to the log. */
    @Test
    void aStoppedDatabaseIsAFailureThatDoesNotShowTheAddress() {
        try (PgVectorStore store = new PgVectorStore("jdbc:postgresql://127.0.0.1:1/vectors?user=u&password=hidden")) {
            assertThatThrownBy(() -> store.fingerprints("rules")).isInstanceOf(AssistantUnavailableException.class)
                    .hasMessageStartingWith("the vector database did not answer")
                    .hasMessageNotContainingAny("hidden", "127.0.0.1");
        }
    }
}
