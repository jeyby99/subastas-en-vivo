package com.liveauctions.api.auction.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.liveauctions.api.assistant.application.DailyLimit;
import com.liveauctions.api.assistant.domain.DailyLimitReachedException;
import com.liveauctions.api.auction.application.port.out.PhotoDescriber;
import com.liveauctions.api.auction.domain.ItemPhoto;
import com.liveauctions.api.auction.domain.ItemSuggestion;
import com.liveauctions.api.auction.domain.SuggestionUnavailableException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** GPW-152, criteria 4, 7 and 9, without the real provider. */
class SuggestItemTextServiceTest {

    private static final UUID SELLER = UUID.randomUUID();
    private static final ItemPhoto PHOTO = new ItemPhoto(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF});

    private final List<ItemPhoto> sent = new ArrayList<>();
    private final DailyLimit limit = new DailyLimit(3, 2, Clock.systemUTC());

    private SuggestItemTextService answering(String title, String description) {
        return new SuggestItemTextService(Optional.of(photo -> {
            sent.add(photo);
            return new PhotoDescriber.Draft(title, description);
        }), limit);
    }

    @Test
    void theModelSeesThePhotoAndItsAnswerIsCleaned() {
        ItemSuggestion suggestion = answering("<b>Guitarra</b>", "Cuerpo de madera.").suggest(SELLER, PHOTO);

        assertThat(suggestion).isEqualTo(new ItemSuggestion("Guitarra", "Cuerpo de madera."));
        assertThat(sent).containsExactly(PHOTO);
    }

    @Test
    void overTheLimitOfTheDayTheModelIsNotCalled() {
        SuggestItemTextService service = answering("Guitarra", "");
        service.suggest(SELLER, PHOTO);
        service.suggest(SELLER, PHOTO);

        assertThatThrownBy(() -> service.suggest(SELLER, PHOTO)).isInstanceOf(DailyLimitReachedException.class);
        assertThat(sent).hasSize(2);
    }

    /** As GPW-153 agreed: that call can count in the quota of the key too. */
    @Test
    void aCallThatFailsCountsToo() {
        SuggestItemTextService failing = new SuggestItemTextService(Optional.of(photo -> {
            throw new SuggestionUnavailableException("it did not answer");
        }), limit);
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> failing.suggest(SELLER, PHOTO)).isInstanceOf(SuggestionUnavailableException.class);
        }

        assertThatThrownBy(() -> failing.suggest(SELLER, PHOTO)).isInstanceOf(DailyLimitReachedException.class);
    }

    @Test
    void withoutAProviderItIsUnavailableAndNothingIsCounted() {
        SuggestItemTextService off = new SuggestItemTextService(Optional.empty(), new DailyLimit(0, 0, Clock.systemUTC()));

        assertThatThrownBy(() -> off.suggest(SELLER, PHOTO)).isInstanceOf(SuggestionUnavailableException.class);
    }
}
