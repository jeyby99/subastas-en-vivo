package com.liveauctions.api.payment.adapter.out.n8n;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionOutcome;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.Seller;
import com.liveauctions.api.auction.domain.Winner;
import com.liveauctions.api.payment.domain.PaymentAttempt;
import com.liveauctions.api.payment.domain.PaymentStatus;
import com.liveauctions.api.shared.n8n.N8nWebhook;
import com.liveauctions.api.user.application.port.in.CurrentUserUseCase;
import com.liveauctions.api.user.domain.PendingPayment;
import com.liveauctions.api.user.domain.Role;
import com.liveauctions.api.user.domain.UserAccount;
import com.sun.net.httpserver.HttpServer;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** GPW-85: the call for a declined charge. The attempts and the log are in N8nClosingNoticesTest. */
class N8nDeclineNoticesTest {

    private static final Path EXAMPLE_CALL = Path.of("..", "..", "infra", "n8n", "example-decline.json");
    private static final UUID AUCTION_ID = UUID.fromString("5c5bed78-9778-4738-ab6b-f8cc72ee5c26");
    private static final Instant CLOSED_AT = Instant.parse("2026-12-28T15:04:05Z");
    private static final UserAccount CARLOS = new UserAccount(UUID.randomUUID(), "carlos@example.com", "Carlos R.",
            "Quito", Set.of(Role.BUYER), true);

    /** infra/n8n/check.py calls the workflow with the same file, so the two sides cannot drift apart. */
    @Test
    void sendsTheCallOfTheContractWithTheToken() throws Exception {
        LinkedBlockingQueue<List<String>> calls = new LinkedBlockingQueue<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            calls.add(List.of(exchange.getRequestHeaders().getFirst(N8nWebhook.TOKEN_HEADER),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        N8nDeclineNotices notices = new N8nDeclineNotices(
                URI.create("http://localhost:" + server.getAddress().getPort() + "/"), "the-token",
                id -> auction(), new OnlyCarlos());
        try {
            notices.chargeDeclined(new PaymentAttempt(UUID.fromString("0b7c1f7e-3f0a-4d55-9a53-1c9a1c1b8e85"),
                    AUCTION_ID, UUID.randomUUID(), 1, PaymentStatus.PENDING, new BigDecimal("125.00"),
                    PaymentAttempt.CURRENCY, null, "pi_1", CLOSED_AT, null), CLOSED_AT.plusSeconds(86_400));

            List<String> call = calls.poll(5, TimeUnit.SECONDS);
            assertThat(call).isNotNull();
            assertThat(call.get(0)).isEqualTo("the-token");
            assertThat(JsonPath.<Map<String, Object>>read(call.get(1), "$"))
                    .isEqualTo(JsonPath.read(Files.readString(EXAMPLE_CALL), "$"));
        } finally {
            notices.destroy();
            server.stop(0);
        }
    }

    private static Auction auction() {
        return new Auction(AUCTION_ID, new Seller(UUID.randomUUID(), "Ana P.", "Quito"), "Vintage camera",
                "Works fine", Category.CAMERAS, null, new BigDecimal("100.00"), new BigDecimal("125.00"),
                new BigDecimal("5.00"), 2, CARLOS.id(), UUID.randomUUID(), AuctionStatus.CLOSED,
                AuctionOutcome.PENDING, new Winner(CARLOS.id(), CARLOS.displayName()), CLOSED_AT, 5,
                CLOSED_AT.minusSeconds(3600));
    }

    private record OnlyCarlos() implements CurrentUserUseCase {

        @Override
        public UserAccount current(UUID userId) {
            assertThat(userId).isEqualTo(CARLOS.id());
            return CARLOS;
        }

        @Override
        public List<PendingPayment> pendingPayments(UUID userId) {
            throw new UnsupportedOperationException();
        }
    }
}
