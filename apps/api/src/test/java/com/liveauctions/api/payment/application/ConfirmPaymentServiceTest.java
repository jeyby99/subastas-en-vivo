package com.liveauctions.api.payment.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.auction.application.port.out.WinnerPayments;
import com.liveauctions.api.payment.application.port.in.ConfirmPaymentUseCase.Confirmation;
import com.liveauctions.api.payment.domain.PaymentAttempt;
import com.liveauctions.api.payment.domain.PaymentStatus;
import com.liveauctions.api.payment.domain.ProviderEvent;
import com.liveauctions.api.payment.domain.WinningBid;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** GPW-133, criteria 2, 3, 5 and 6: what a provider event changes, and what it never changes. */
class ConfirmPaymentServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-08T15:00:00Z"), ZoneOffset.UTC);

    private final InMemoryPayments store = new InMemoryPayments();
    private final InMemoryPayments.SimulatedProvider provider = new InMemoryPayments.SimulatedProvider(store);
    private final InMemoryPayments.RecordingNotifications notifications =
            new InMemoryPayments.RecordingNotifications(store);
    private final InMemoryCards cards = new InMemoryCards(store.transactions);
    private final InMemoryPayments.RecordingAlerts alerts = new InMemoryPayments.RecordingAlerts(store);
    private final List<Map.Entry<UUID, Instant>> declines = new ArrayList<>();
    private final ConfirmPaymentService service = new ConfirmPaymentService(store, store, store,
            new PaymentRecovery(store, cards), WinnerPayments.NONE, notifications, alerts,
            (declined, deadline) -> declines.add(Map.entry(declined.id(), deadline)), store.transactions, CLOCK);

    private UUID auctionId;
    private PaymentAttempt attempt;

    @BeforeEach
    void chargeAWinner() {
        WinningBid winningBid = new WinningBid(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                new BigDecimal("125.50"));
        store.winningBids.put(winningBid.auctionId(), winningBid);
        new ChargeWinnerService(store, new InMemoryCards(store.transactions), provider, alerts,
                store.transactions, CLOCK).chargeWinner(winningBid.auctionId());
        auctionId = winningBid.auctionId();
        attempt = store.only();
    }

    private ProviderEvent event(String id, String type) {
        return new ProviderEvent(id, type, attempt.providerReference(), attempt.id(), 12_550L, "usd");
    }

    @Test
    void aSucceededPaymentSellsTheAuctionAndTellsTheScreensAfterTheCommit() {
        Confirmation result = service.confirm(event("evt_1", ProviderEvent.PAYMENT_SUCCEEDED));

        assertThat(result).isEqualTo(Confirmation.APPLIED);
        assertThat(store.only().status()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(store.soldAuctions).containsExactly(auctionId);
        assertThat(store.auctionVersions).containsEntry(auctionId, 1L);
        assertThat(store.lockedAuctions).containsExactly(auctionId);
        assertThat(notifications.changed).containsExactly(auctionId);
        assertThat(notifications.insideTransaction).isFalse();
    }

    @Test
    void theSameEventTwiceChangesTheAuctionOnce() {
        ProviderEvent succeeded = event("evt_1", ProviderEvent.PAYMENT_SUCCEEDED);

        Confirmation first = service.confirm(succeeded);
        Confirmation second = service.confirm(succeeded);

        assertThat(first).isEqualTo(Confirmation.APPLIED);
        assertThat(second).isEqualTo(Confirmation.DUPLICATE);
        assertThat(store.auctionVersions).containsEntry(auctionId, 1L);
        assertThat(notifications.changed).hasSize(1);
    }

    @Test
    void aFailedPaymentKeepsTheAuctionPending() {
        Confirmation result = service.confirm(event("evt_1", ProviderEvent.PAYMENT_FAILED));

        assertThat(result).isEqualTo(Confirmation.APPLIED);
        assertThat(store.only().status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(store.soldAuctions).isEmpty();
        assertThat(store.auctionVersions).containsEntry(auctionId, 1L);
        assertThat(notifications.changed).containsExactly(auctionId);
    }

    /** GPW-91, criterion 3. */
    @Test
    void aFailedPaymentTellsTheTeamOnceAndAfterTheCommit() {
        ProviderEvent failed = event("evt_1", ProviderEvent.PAYMENT_FAILED);

        service.confirm(failed);
        service.confirm(failed);
        service.confirm(event("evt_2", ProviderEvent.PAYMENT_FAILED));

        assertThat(alerts.reasons).containsExactly(Map.entry(attempt.id(), List.of("declined")));
        assertThat(alerts.insideTransaction).isFalse();
    }

    @Test
    void aFailedPaymentTellsTheWinnerOnceUntilWhenTheyCanPay() {
        ProviderEvent failed = event("evt_1", ProviderEvent.PAYMENT_FAILED);

        service.confirm(failed);
        service.confirm(failed);

        assertThat(declines).containsExactly(Map.entry(attempt.id(), CLOCK.instant().plusSeconds(86_400)));
    }

    @Test
    void aPaymentThatDidNotFailTellsNobodyThatItDid() {
        service.confirm(event("evt_1", ProviderEvent.PAYMENT_SUCCEEDED));
        service.confirm(event("evt_2", ProviderEvent.PAYMENT_FAILED)); // late: the payment is already final

        assertThat(alerts.reasons).isEmpty();
        assertThat(declines).isEmpty();
    }

    @Test
    void aFinalPaymentNeverMovesAgain() {
        service.confirm(event("evt_1", ProviderEvent.PAYMENT_SUCCEEDED));

        Confirmation late = service.confirm(event("evt_2", ProviderEvent.PAYMENT_FAILED));

        assertThat(late).isEqualTo(Confirmation.IGNORED);
        assertThat(store.only().status()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(store.auctionVersions).containsEntry(auctionId, 1L);
    }

    @Test
    void aPaymentThePlatformDidNotCreateChangesNothing() {
        ProviderEvent unknown = new ProviderEvent("evt_1", ProviderEvent.PAYMENT_SUCCEEDED, "pi_someone_else",
                null, 12_550L, "usd");

        assertThat(service.confirm(unknown)).isEqualTo(Confirmation.IGNORED);
        assertThat(store.only().status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(store.soldAuctions).isEmpty();
        assertThat(notifications.changed).isEmpty();
    }

    @Test
    void anUnhandledTypeChangesNothing() {
        assertThat(service.confirm(event("evt_1", "charge.refunded"))).isEqualTo(Confirmation.IGNORED);
        assertThat(store.only().status()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void anEventForAnotherAmountChangesNothing() {
        ProviderEvent cheaper = new ProviderEvent("evt_1", ProviderEvent.PAYMENT_SUCCEEDED,
                attempt.providerReference(), attempt.id(), 100L, "usd");

        assertThat(service.confirm(cheaper)).isEqualTo(Confirmation.IGNORED);
        assertThat(store.only().status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(store.soldAuctions).isEmpty();
    }

    @Test
    void theEventIsFoundByTheProviderIdWhenTheMetadataIsMissing() {
        ProviderEvent withoutMetadata = new ProviderEvent("evt_1", ProviderEvent.PAYMENT_SUCCEEDED,
                attempt.providerReference(), null, 12_550L, "usd");

        assertThat(service.confirm(withoutMetadata)).isEqualTo(Confirmation.APPLIED);
        assertThat(store.soldAuctions).containsExactly(auctionId);
    }

    @Test
    void aSoldAuctionHasNoBidLeftToCharge() {
        service.confirm(event("evt_1", ProviderEvent.PAYMENT_SUCCEEDED));

        new ChargeWinnerService(store, new InMemoryCards(store.transactions), provider, alerts,
                store.transactions, CLOCK).chargeWinner(auctionId);

        assertThat(provider.requests).hasSize(1);
        assertThat(store.attempts).hasSize(1);
    }
}
