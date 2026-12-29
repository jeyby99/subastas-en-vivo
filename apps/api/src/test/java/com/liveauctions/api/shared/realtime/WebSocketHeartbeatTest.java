package com.liveauctions.api.shared.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.AbstractSubscribableChannel;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.mock.web.MockServletContext;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

/** Point 8 of GPW-199: both sides send signs of life, so a quiet room stays open. */
class WebSocketHeartbeatTest {

    /** What the web app asks for in realtime.ts. */
    private static final long[] ASKED_BY_THE_WEB = {10_000, 10_000};

    @Test
    void theServerSendsEveryTenSecondsAndExpectsOneAMinuteFromABackgroundTab() throws Exception {
        try (AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new MockServletContext());
            context.getEnvironment().getPropertySources().addFirst(
                    new MapPropertySource("test", Map.of("app.cors.allowed-origins", "http://localhost")));
            context.register(WebSocketConfiguration.class);
            context.refresh();
            BlockingQueue<Message<?>> answers = new LinkedBlockingQueue<>();
            context.getBean("clientOutboundChannel", AbstractSubscribableChannel.class).subscribe(answers::add);

            SimpMessageHeaderAccessor connect = SimpMessageHeaderAccessor.create(SimpMessageType.CONNECT);
            connect.setSessionId("tab-1");
            connect.setHeader(SimpMessageHeaderAccessor.HEART_BEAT_HEADER, ASKED_BY_THE_WEB);
            context.getBean("clientInboundChannel", AbstractSubscribableChannel.class)
                    .send(MessageBuilder.createMessage(new byte[0], connect.getMessageHeaders()));

            Message<?> connected = answers.poll(5, TimeUnit.SECONDS);
            assertThat(connected).isNotNull();
            assertThat(SimpMessageHeaderAccessor.getMessageType(connected.getHeaders()))
                    .isEqualTo(SimpMessageType.CONNECT_ACK);
            assertThat(SimpMessageHeaderAccessor.getHeartbeat(connected.getHeaders()))
                    .containsExactly(10_000, 60_000);
        }
    }
}
