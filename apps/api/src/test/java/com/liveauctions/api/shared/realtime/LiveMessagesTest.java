package com.liveauctions.api.shared.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.lettuce.core.RedisURI;
import java.net.ServerSocket;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.messaging.Message;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessagingTemplate;

/** What one instance does without Valkey. TwoInstancesTest covers two instances with a real one. */
class LiveMessagesTest {

    private final List<Message<?>> sent = new CopyOnWriteArrayList<>();

    @Test
    void withoutAnAddressItSendsOnlyToItsOwnScreens() {
        try (var context = start("")) {
            context.getBean(LiveMessages.class).send("/topic/auctions/1/price", Map.of("bidCount", 1));

            assertTheScreensGotIt(1);
        }
    }

    @Test
    void withValkeyDownItStartsAndItsOwnScreensStillGetEveryEventAtOnce() throws Exception {
        Instant before = Instant.now();
        try (var context = start("redis://localhost:" + closedPort())) {
            for (int i = 0; i < 20; i++) {
                context.getBean(LiveMessages.class).send("/topic/auctions/1/price", Map.of("bidCount", 1));
            }

            assertTheScreensGotIt(20);
            assertThat(Duration.between(before, Instant.now())).isLessThan(Duration.ofSeconds(5));
        }
    }

    @Test
    void aValkeyThatDoesNotAnswerDoesNotDelayTheBids() throws Exception {
        try (ServerSocket silent = new ServerSocket(0); // accepts the connection and never answers
                var context = start("redis://localhost:" + silent.getLocalPort())) {
            Instant before = Instant.now();
            for (int i = 0; i < 20; i++) {
                context.getBean(LiveMessages.class).send("/topic/auctions/1/price", Map.of("bidCount", 1));
            }

            assertTheScreensGotIt(20);
            assertThat(Duration.between(before, Instant.now())).isLessThan(Duration.ofSeconds(1));
        }
    }

    @Test
    void itKeepsLookingForAValkeyThatWasDownWhenItStarted() throws Exception {
        int port = closedPort();
        try (var context = start("redis://localhost:" + port)) {
            Thread.sleep(1000); // the first try fails
            try (ServerSocket valkey = new ServerSocket(port)) {
                valkey.setSoTimeout(8000);
                assertThat(valkey.accept().isConnected()).isTrue();
            }
        }
    }

    /** After Valkey cuts a connection that is still opening, the client can stay subscribed twice. */
    @Test
    void anEventOfAnotherInstanceThatArrivesTwiceIsShownOnce() {
        var messages = new SharedLiveMessages(screens(), RedisURI.create("redis://localhost:1"));

        for (String text : List.of("a\n1", "a\n1", "b\n1", "a\n2", "a\n1", "b\n1")) {
            messages.receive(text + "\n/topic/auctions/1/price\n{\"bidCount\":1}");
        }

        assertTheScreensGotIt(3); // 1 and 2 of the instance "a", and 1 of the instance "b"
    }

    @Test
    void aRedissAddressEncryptsTheConnection() throws Exception {
        try (ServerSocket valkey = new ServerSocket(0);
                var context = start("rediss://localhost:" + valkey.getLocalPort())) {
            valkey.setSoTimeout(5000);
            var connection = valkey.accept();
            connection.setSoTimeout(5000);

            assertThat(connection.getInputStream().read()).as("first byte of a TLS handshake").isEqualTo(0x16);
        }
    }

    @Test
    void aWrongAddressStopsTheStartWithoutShowingIt() {
        assertThatThrownBy(() -> start("https://user:hidden-password@cache"))
                .rootCause().hasMessageContaining("APP_VALKEY_URL").hasMessageNotContaining("hidden-password");
    }

    private void assertTheScreensGotIt(int times) {
        assertThat(sent).hasSize(times).allSatisfy(message -> {
            assertThat(SimpMessageHeaderAccessor.getDestination(message.getHeaders())).isEqualTo("/topic/auctions/1/price");
            assertThat(new String((byte[]) message.getPayload())).isEqualTo("{\"bidCount\":1}");
        });
    }

    private AnnotationConfigApplicationContext start(String valkey) {
        var context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(
                new MapPropertySource("test", Map.of("app.valkey.url", valkey)));
        context.registerBean(SimpMessagingTemplate.class, this::screens);
        context.register(LiveMessagesConfiguration.class);
        context.refresh();
        return context;
    }

    private SimpMessagingTemplate screens() {
        var template = new SimpMessagingTemplate((message, timeout) -> sent.add(message));
        template.setMessageConverter(new JacksonJsonMessageConverter());
        return template;
    }

    private static int closedPort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
