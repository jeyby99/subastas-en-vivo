package com.liveauctions.api.auction.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.liveauctions.api.assistant.application.DailyLimit;
import com.liveauctions.api.auction.application.SuggestItemTextService;
import com.liveauctions.api.auction.application.port.in.SuggestItemTextUseCase;
import com.liveauctions.api.auction.application.port.out.PhotoDescriber;
import com.liveauctions.api.auction.domain.InvalidAuctionException;
import com.liveauctions.api.auction.domain.ItemPhoto;
import com.liveauctions.api.auction.domain.SuggestionUnavailableException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.ImportSelector;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** GPW-152, criteria 4 to 8, with the real security rules and a fake provider. It needs no database. */
@WebMvcTest(controllers = ItemSuggestionController.class,
        properties = "app.jwt.secret=dGVzdC1vbmx5LWp3dC1zZWNyZXQtZm9yLWxpdmUtYXVjdGlvbnMtYXBp")
@Import({ItemSuggestionControllerTest.SecurityRules.class, ItemSuggestionControllerTest.FakeProvider.class})
@ExtendWith(OutputCaptureExtension.class)
class ItemSuggestionControllerTest {

    private static final String PHOTO_MARK = "never-log-this-photo";
    private static final byte[] JPEG = jpeg(PHOTO_MARK);
    private static final int PER_USER = 3;

    /** The class is not public, and a test of one controller does not look for it. */
    static class SecurityRules implements ImportSelector {
        @Override
        public String[] selectImports(AnnotationMetadata metadata) {
            return new String[] {"com.liveauctions.api.shared.security.SecurityConfiguration"};
        }
    }

    @TestConfiguration
    static class FakeProvider implements PhotoDescriber {

        private final AtomicInteger calls = new AtomicInteger();
        private volatile Supplier<Draft> answer;

        @Override
        public Draft describe(ItemPhoto photo) {
            calls.incrementAndGet();
            return answer.get();
        }

        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }

        @Bean
        SuggestItemTextUseCase suggestions(Clock clock) {
            return new SuggestItemTextService(Optional.of(this), new DailyLimit(1_000, PER_USER, clock));
        }
    }

    @Autowired
    private MockMvc http;

    @Autowired
    private FakeProvider provider;

    private final UUID seller = UUID.randomUUID();

    @BeforeEach
    void answerWell() {
        provider.calls.set(0);
        provider.answer = () -> new PhotoDescriber.Draft("<b>Guitarra acústica</b>", "Cuerpo de madera.");
    }

    private static byte[] jpeg(String content) {
        byte[] text = content.getBytes(StandardCharsets.UTF_8);
        byte[] file = new byte[text.length + 3];
        file[0] = (byte) 0xFF;
        file[1] = (byte) 0xD8;
        file[2] = (byte) 0xFF;
        System.arraycopy(text, 0, file, 3, text.length);
        return file;
    }

    private ResultActions send(byte[] file, String role) throws Exception {
        return http.perform(post("/api/auctions/suggestion").contentType(MediaType.IMAGE_JPEG).content(file)
                .with(jwt().jwt(token -> token.subject(seller.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    @Test
    void aSellerGetsOnlyATitleAndADescription() throws Exception {
        send(JPEG, "SELLER").andExpect(status().isOk())
                .andExpect(jsonPath("$", aMapWithSize(2)))
                .andExpect(jsonPath("$.title").value("Guitarra acústica"))
                .andExpect(jsonPath("$.description").value("Cuerpo de madera."));
    }

    @Test
    void nobodyElseReachesTheProvider() throws Exception {
        http.perform(post("/api/auctions/suggestion").contentType(MediaType.IMAGE_JPEG).content(JPEG))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        send(JPEG, "BUYER").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));

        assertThat(provider.calls).hasValue(0);
    }

    @Test
    void aWrongFileNeverReachesTheProvider() throws Exception {
        byte[] tooLarge = Arrays.copyOf(JPEG, ItemPhoto.MAXIMUM_BYTES + 1);
        for (byte[] file : new byte[][] {"not a photo".getBytes(StandardCharsets.UTF_8), new byte[0], tooLarge}) {
            send(file, "SELLER").andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.params.field").value("photo"));
        }

        assertThat(provider.calls).hasValue(0);
    }

    /** The browser was closed in the middle: it is not an error of the server. */
    @Test
    void aPhotoThatStopsArrivingIsRefused() {
        InputStream broken = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("connection reset");
            }
        };
        Jwt token = Jwt.withTokenValue("t").header("alg", "none").subject(seller.toString()).build();

        assertThatThrownBy(() -> new ItemSuggestionController((id, photo) -> null).suggest(token, broken))
                .isInstanceOf(InvalidAuctionException.class);
    }

    @Test
    void overTheLimitOfTheDayItAnswers429() throws Exception {
        for (int i = 0; i < PER_USER; i++) {
            send(JPEG, "SELLER").andExpect(status().isOk());
        }

        send(JPEG, "SELLER").andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
        assertThat(provider.calls).hasValue(PER_USER);
    }

    @Test
    void theLogHasTheResultAndTheTimeButNeverThePhotoOrTheText(CapturedOutput output) throws Exception {
        send(JPEG, "SELLER").andExpect(status().isOk());
        send("not a photo".getBytes(StandardCharsets.UTF_8), "SELLER").andExpect(status().isBadRequest());
        provider.answer = () -> {
            throw new SuggestionUnavailableException("the provider answered 500");
        };
        send(JPEG, "SELLER").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SUGGESTION_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value("The suggestion is not available now. Try again later."));

        assertThat(output.getAll())
                .containsPattern("Item suggestion: done, in \\d+ ms")
                .containsPattern("Item suggestion: not a valid photo, in \\d+ ms")
                .containsPattern("Item suggestion: unavailable \\(the provider answered 500\\), in \\d+ ms")
                .doesNotContain(PHOTO_MARK).doesNotContain("Guitarra").doesNotContain("madera")
                .doesNotContain("ERROR");
    }
}
