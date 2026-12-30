package com.liveauctions.api.auction.adapter.out.notifications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.liveauctions.api.auction.application.port.out.ClosingNotices;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionOutcome;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.Seller;
import com.liveauctions.api.auction.domain.Winner;
import com.liveauctions.notifications.v1.AuctionClosedRequest;
import com.liveauctions.notifications.v1.Outcome;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** GPW-157, criteria 1 to 4 on the side of the API: a real gRPC call to a server on this computer. */
@ExtendWith(OutputCaptureExtension.class)
class GrpcClosingNoticesTest {

    private static final Instant NOW = Instant.parse("2026-12-29T15:00:00Z");
    private static final Seller ANA = new Seller(UUID.randomUUID(), "Ana", "Quito");
    private static final Winner SARA = new Winner(UUID.randomUUID(), "Sara");

    private FakeNotifications service;
    private GrpcClosingNotices notices;

    @BeforeEach
    void start() throws Exception {
        service = new FakeNotifications();
        notices = new GrpcClosingNotices(service.address());
    }

    @AfterEach
    void stop() throws Exception {
        notices.destroy();
        service.close();
    }

    private static Auction closed(Winner winner) {
        int bids = winner == null ? 0 : 2;
        return new Auction(UUID.randomUUID(), ANA, "Vintage camera", "Works fine", Category.CAMERAS, null,
                new BigDecimal("120.00"), new BigDecimal("125.50"), new BigDecimal("5.00"), bids,
                winner == null ? null : winner.id(), winner == null ? null : UUID.randomUUID(), AuctionStatus.CLOSED,
                winner == null ? AuctionOutcome.CLOSED_WITHOUT_SALE : AuctionOutcome.PENDING, winner, NOW, 3, NOW);
    }

    private AuctionClosedRequest onlyCall() {
        await().atMost(Duration.ofSeconds(5)).until(() -> service.calls.size() == 1);
        return service.calls.get(0);
    }

    @Test
    void sendsTheSellerTheWinnerAndThePriceWithoutPersonalData() {
        Auction auction = closed(SARA);

        notices.auctionClosed(auction);

        AuctionClosedRequest call = onlyCall();
        assertThat(call).isEqualTo(AuctionClosedRequest.newBuilder().setAuctionId(auction.id().toString())
                .setTitle("Vintage camera").setOutcome(Outcome.OUTCOME_WITH_WINNER)
                .setSellerId(ANA.id().toString()).setWinnerId(SARA.id().toString()).setFinalPrice("125.50").build());
        assertThat(call.toString()).doesNotContain("Ana").doesNotContain("Sara");
    }

    @Test
    void aCloseWithoutBidsHasNeitherWinnerNorPrice() {
        notices.auctionClosed(closed(null));

        AuctionClosedRequest call = onlyCall();
        assertThat(call.getOutcome()).isEqualTo(Outcome.OUTCOME_WITHOUT_BIDS);
        assertThat(call.getWinnerId()).isEmpty();
        assertThat(call.getFinalPrice()).isEmpty();
    }

    @Test
    void aServiceThatDoesNotAnswerLeavesOneWarningAndMakesNobodyWait(CapturedOutput output) {
        service.frozen = true;
        Auction auction = closed(SARA);

        assertThat(Duration.ofNanos(timeOf(() -> notices.auctionClosed(auction)))).isLessThan(Duration.ofMillis(900));

        await().atMost(Duration.ofSeconds(5)).until(() -> output.getAll().contains("DEADLINE_EXCEEDED"));
        assertThat(output.getAll()).containsOnlyOnce("No notice of the close of auction " + auction.id());
    }

    @Test
    void aStoppedServiceLeavesOneWarning(CapturedOutput output) {
        service.close();
        Auction auction = closed(SARA);

        notices.auctionClosed(auction);

        await().atMost(Duration.ofSeconds(5))
                .until(() -> output.getAll().contains("No notice of the close of auction " + auction.id()));
    }

    @Test
    void withoutAnAddressNobodyIsCalled() {
        assertThat(new NotificationsConfiguration().grpcClosingNotices(" ")).isSameAs(ClosingNotices.NONE);
    }

    private static long timeOf(Runnable work) {
        long start = System.nanoTime();
        work.run();
        return System.nanoTime() - start;
    }
}
