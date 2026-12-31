package com.liveauctions.api.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.assistant.application.port.in.AskAssistantUseCase;
import com.liveauctions.api.assistant.application.port.out.Embeddings;
import com.liveauctions.api.assistant.application.port.out.VectorStore;
import com.liveauctions.api.assistant.application.port.out.VectorStore.Match;
import com.liveauctions.api.assistant.domain.Answer;
import com.liveauctions.api.assistant.domain.AssistantUnavailableException;
import com.liveauctions.api.assistant.domain.Passage;
import com.liveauctions.api.auction.application.port.in.PublishAuctionUseCase;
import com.liveauctions.api.auction.application.port.in.SearchByMeaningUseCase;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

/**
 * GPW-153, criterion 8: 20 questions and 5 searches with the real provider. It never runs in CI, because it needs
 * a key and uses the free limit of a person. How to run it: apps/api/README.md. It writes what it measured in
 * docs/quality/assistant-evaluation.md, also when the result is not good enough.
 */
@EnabledIfEnvironmentVariable(named = "ASSISTANT_EVALUATION", matches = "true")
@SpringBootTest(properties = {"app.closing.enabled=false", "app.ai.daily-limit=1000",
        "app.ai.daily-limit-per-user=1000"})
@Import(TestcontainersConfiguration.class)
@Testcontainers
@DirtiesContext
class AssistantEvaluationTest {

    private static final Path REPORT = Path.of("..", "..", "docs", "quality", "assistant-evaluation.md");
    /** The free tier accepts a few calls each minute. */
    private static final Duration BETWEEN_QUESTIONS = Duration.ofSeconds(5);
    private static final Duration AFTER_A_REFUSAL = Duration.ofSeconds(30);
    private static final UUID PERSON = UUID.randomUUID();

    @Container
    private static final PostgreSQLContainer VECTORS = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void useTheVectors(DynamicPropertyRegistry registry) {
        registry.add("app.vector-datasource.url", () -> VECTORS.getJdbcUrl()
                + (VECTORS.getJdbcUrl().contains("?") ? "&" : "?")
                + "user=" + VECTORS.getUsername() + "&password=" + VECTORS.getPassword());
    }

    record Evaluation(List<Question> questions, List<Item> auctions, List<Search> searches) {
    }

    record Question(String text, List<String> rules) {
    }

    record Item(String title, String description) {
    }

    record Search(String text, String auction) {
    }

    @Autowired
    private AskAssistantUseCase assistant;

    @Autowired
    private SearchByMeaningUseCase searching;

    @Autowired
    private PublishAuctionUseCase publishing;

    @Autowired
    private Embeddings embeddings;

    @Autowired
    private VectorStore vectors;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper json;

    @Value("${app.ai.model}")
    private String model;

    @Value("${app.assistant.maximum-distance}")
    private double maximumDistance;

    @Test
    void theAssistantAnswersWithTheRightRuleOrDoesNotAnswer() throws Exception {
        Evaluation evaluation = read();
        publish(evaluation.auctions());
        await().atMost(Duration.ofMinutes(1)).until(() -> vectors.fingerprints("rules").size() == 17
                && vectors.fingerprints("auctions").size() == evaluation.auctions().size());

        int right = 0;
        int wronglyAnswered = 0;
        double farthestRight = 0;
        double closestWithoutAnswer = 2;
        List<String> questions = new ArrayList<>();
        for (Question question : evaluation.questions()) {
            Thread.sleep(BETWEEN_QUESTIONS.toMillis());
            List<Match> closest = patiently(() -> vectors.closest("rules", vectors.fingerprints("rules").keySet(),
                    embeddings.ofQuestion(question.text()), 4));
            Answer answer = patiently(() -> assistant.ask(PERSON, question.text()));
            List<String> sources = answer.sources().stream().map(Passage::id).toList();
            boolean good;
            if (question.rules().isEmpty()) {
                good = !answer.answered();
                wronglyAnswered += good ? 0 : 1;
                closestWithoutAnswer = Math.min(closestWithoutAnswer, closest.get(0).distance());
            } else {
                good = answer.answered() && question.rules().stream().anyMatch(sources::contains);
                right += good ? 1 : 0;
                farthestRight = Math.max(farthestRight, closest.stream()
                        .filter(match -> question.rules().contains(match.id())).mapToDouble(Match::distance)
                        .min().orElse(2));
            }
            questions.add(String.format(Locale.ROOT, "| %s | %s | %s %.3f | %s | %s | %s |", question.text(),
                    question.rules().isEmpty() ? "None" : String.join(", ", question.rules()),
                    closest.get(0).id(), closest.get(0).distance(),
                    closest.get(0).distance() <= maximumDistance ? "Yes" : "No",
                    sources.isEmpty() ? "No answer" : answer.text().replace("|", "/") + " (" + String.join(", ", sources) + ")",
                    good ? "Right" : "**Wrong**"));
        }

        int first = 0;
        List<String> searches = new ArrayList<>();
        for (Search search : evaluation.searches()) {
            List<String> titles = patiently(() -> searching.search(PERSON, search.text())).stream()
                    .map(Auction::title).toList();
            int place = titles.indexOf(search.auction()) + 1;
            first += place == 1 ? 1 : 0;
            searches.add("| %s | %s | %s | %s |".formatted(search.text(), search.auction(),
                    place == 0 ? "Not found" : place, titles.isEmpty() ? "" : titles.get(0)));
        }

        Files.writeString(REPORT, String.format(Locale.ROOT, """
                # Evaluation of the assistant with the real provider

                Jira: GPW-153. `AssistantEvaluationTest` writes this file; do not edit it by hand. The questions are in `apps/api/src/test/resources/assistant/evaluation.json`, and [the README of the API](../../apps/api/README.md) says how to run it again.

                | Measure | Result |
                |---|---|
                | Date | %s |
                | Models | `%s` and `%s` |
                | Questions with an answer: right source | %d of %d (the goal is 13 of 15) |
                | Questions without an answer that got one | %d (the goal is 0) |
                | Searches with the right auction in the first place | %d of %d |
                | Maximum distance in use | %.2f |
                | The right rule, at most at | %.3f |
                | Questions without an answer, at least at | %.3f |

                ## Questions

                "Model" says whether the language model was called.

                | Question | Expected | Closest rule | Model | Answer | Result |
                |---|---|---|---|---|---|
                %s

                ## Searches

                Twelve open auctions.

                | Search | Expected | Place | First result |
                |---|---|---|---|
                %s
                """, LocalDate.now(), embeddings.model(), model, right,
                evaluation.questions().stream().filter(question -> !question.rules().isEmpty()).count(),
                wronglyAnswered, first, evaluation.searches().size(), maximumDistance, farthestRight,
                closestWithoutAnswer, String.join("\n", questions), String.join("\n", searches)));

        assertThat(right).as("right sources: see %s", REPORT).isGreaterThanOrEqualTo(13);
        assertThat(wronglyAnswered).as("questions that must not have an answer: see %s", REPORT).isZero();
        assertThat(first).as("searches with the right auction first: see %s", REPORT)
                .isEqualTo(evaluation.searches().size());
    }

    /** A refusal of the provider is not a wrong answer: it waits and asks again, and then it stops the evaluation. */
    private static <T> T patiently(Supplier<T> call) throws InterruptedException {
        for (int attempt = 1; ; attempt++) {
            try {
                return call.get();
            } catch (AssistantUnavailableException e) {
                if (attempt == 3) {
                    throw e;
                }
                Thread.sleep(AFTER_A_REFUSAL.toMillis());
            }
        }
    }

    private Evaluation read() throws IOException {
        try (InputStream file = getClass().getResourceAsStream("/assistant/evaluation.json")) {
            return json.readValue(file, Evaluation.class);
        }
    }

    private void publish(List<Item> auctions) {
        UUID seller = UUID.randomUUID();
        jdbc.update("""
                insert into users (id, email, password_hash, display_name, city)
                values (?, ?, 'not-a-real-hash', 'Ana Seller', 'Quito')
                """, seller, seller + "@test.local");
        for (Item item : auctions) {
            publishing.publish(seller, new NewAuction(item.title(), item.description(), Category.HOME,
                    new BigDecimal("20"), Instant.now().plus(2, ChronoUnit.HOURS), null), null);
        }
    }
}
