package com.liveauctions.api.payment.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.payment.application.port.in.ConfirmPaymentUseCase.Confirmation;
import com.liveauctions.api.payment.domain.CardEvent;
import com.liveauctions.api.payment.domain.CardRegistration;
import com.liveauctions.api.payment.domain.PaymentAttempt;
import com.liveauctions.api.payment.domain.PaymentRequest;
import com.liveauctions.api.payment.domain.PaymentStatus;
import com.liveauctions.api.payment.domain.ProviderEvent;
import com.liveauctions.api.payment.domain.SavedCard;
import com.liveauctions.api.payment.domain.WinningBid;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** GPW-85, criteria 1 to 5, 8 and 9: from a declined charge to the next one or to the end, with the real use cases. */
class PaymentRecoveryTest {

    private static final UUID SARA = UUID.randomUUID();
    private static final Instant START = Instant.parse("2026-12-29T15:00:00Z");
    private static final Duration DAY = Duration.ofHours(24);

    private final MovingClock clock = new MovingClock();
    private final InMemoryPayments store = new InMemoryPayments();
    private final InMemoryCards cards = new InMemoryCards(store.transactions);
    private final InMemoryPayments.SimulatedProvider provider = new InMemoryPayments.SimulatedProvider(store);
    private final InMemoryPayments.RecordingNotifications screens = new InMemoryPayments.RecordingNotifications(store);
    private final InMemoryPayments.RecordingAlerts alerts = new InMemoryPayments.RecordingAlerts(store);
    private final PaymentRecovery recovery = new PaymentRecovery(store, cards);
    private final ChargeWinnerService charges =
            new ChargeWinnerService(store, cards, provider, alerts, store.transactions, clock);
    private final List<Instant> toldUntil = new ArrayList<>();
    private final ConfirmPaymentService payments = new ConfirmPaymentService(store, store, store, recovery,
            charges::chargeWinner, screens, alerts, (declined, deadline) -> toldUntil.add(deadline),
            store.transactions, clock);
    private final VerifyCardService newCards = new VerifyCardService(cards, cards, cards, store, store, recovery,
            charges::chargeWinner, screens, store.transactions, clock);
    private final EndRecoveryService end =
            new EndRecoveryService(store, store, screens, store.transactions, clock);

    @BeforeEach
    void saraHasACard() {
        register("pm_1");
    }

    @Test
    void theFirstDeclineGivesTheWinner24Hours() {
        UUID auction = win("125.50");

        decline(auction);

        PaymentAttempt declined = store.only(); // no other card: nothing else is charged
        assertThat(declined.status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(declined.recoveryDeadline()).isEqualTo(START.plus(DAY));
    }

    @Test
    void aNewCardIsChargedForTheSameAmountWithItsOwnKey() {
        UUID auction = win("125.50");
        decline(auction);
        screens.changed.clear();
        clock.now = START.plus(Duration.ofHours(1));

        register("pm_2");

        PaymentAttempt next = last(auction);
        assertThat(next.attemptNumber()).isEqualTo(2);
        assertThat(next.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(next.recoveryDeadline()).isEqualTo(START.plus(DAY));
        assertThat(provider.requests).hasSize(2);
        assertThat(provider.requests.get(1).card()).isEqualTo(card("pm_2"));
        assertThat(provider.requests.get(1).amountInCents()).isEqualTo(12_550L);
        assertThat(provider.requests).extracting(PaymentRequest::idempotencyKey).doesNotHaveDuplicates();
        assertThat(screens.changed).containsExactly(auction);
        assertThat(screens.insideTransaction).isFalse();
        assertThat(store.auctionVersions).containsEntry(auction, 2L); // the decline and the new charge
    }

    @Test
    void aThirdCardWaitsForTheChargeInProgress() {
        UUID auction = win("125.50");
        decline(auction);
        register("pm_2");
        store.lockedAuctions.clear();

        register("pm_3");

        assertThat(provider.requests).hasSize(2);
        assertThat(store.lockedAuctions).containsExactly(auction); // so its decline cannot miss this card
        decline(auction);
        assertThat(last(auction).card()).isEqualTo(card("pm_3"));
        assertThat(alerts.reasons).hasSize(2); // GPW-91: one line for each declined attempt
    }

    @Test
    void theNewChargeSellsTheAuction() {
        UUID auction = win("125.50");
        decline(auction);
        register("pm_2");

        answer(auction, ProviderEvent.PAYMENT_SUCCEEDED);

        assertThat(store.soldAuctions).containsExactly(auction);
    }

    @Test
    void anotherDeclineKeepsTheDeadlineAndAnotherCardCanBeTried() {
        UUID auction = win("125.50");
        decline(auction);
        clock.now = START.plus(Duration.ofHours(23));
        register("pm_2");
        decline(auction);

        assertThat(last(auction).recoveryDeadline()).isEqualTo(START.plus(DAY));
        assertThat(toldUntil).containsExactly(START.plus(DAY), START.plus(DAY));

        register("pm_3");

        assertThat(last(auction).attemptNumber()).isEqualTo(3);
        assertThat(last(auction).card()).isEqualTo(card("pm_3"));
    }

    @Test
    void aCardChangedDuringTheChargeIsUsedAsSoonAsThatChargeIsDeclined() {
        UUID auction = win("125.50");
        register("pm_2");
        assertThat(provider.requests).hasSize(1); // a charge is in progress: never two at once

        decline(auction);

        assertThat(provider.requests).extracting(PaymentRequest::card).containsExactly(card("pm_1"), card("pm_2"));
        assertThat(last(auction).status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(toldUntil).isEmpty(); // the winner has nothing to do yet
    }

    @Test
    void oneCardPaysEveryDeclinedPurchaseAndNoOther() {
        UUID first = win("100.00");
        UUID second = win("200.00");
        UUID inProgress = win("300.00");
        UUID ofAnotherUser = win("400.00", UUID.randomUUID());
        decline(first);
        decline(second);
        decline(ofAnotherUser);
        provider.requests.clear();

        register("pm_2");

        assertThat(provider.requests).extracting(PaymentRequest::auctionId).containsExactlyInAnyOrder(first, second);
        assertThat(last(inProgress).attemptNumber()).isEqualTo(1);
    }

    @Test
    void atTheDeadlineTheCardIsSavedAndTheOldPurchaseIsNotCharged() {
        UUID auction = win("125.50");
        decline(auction);
        clock.now = START.plus(DAY);

        assertThat(register("pm_2")).isEqualTo(Confirmation.APPLIED);

        assertThat(provider.requests).hasSize(1);
        assertThat(last(auction).attemptNumber()).isEqualTo(1);
    }

    /** The events of two registrations can arrive in the other order: the declined card is not tried again. */
    @Test
    void theEventOfAnOlderCardDoesNotRepeatTheDeclinedOne() {
        startRegistration("pm_0", START.minusSeconds(3600));
        UUID auction = win("125.50");
        decline(auction);

        verified("pm_0");

        assertThat(provider.requests).hasSize(1);
    }

    @Test
    void aNewChargeThatDidNotReachTheProviderIsSentByTheRetry() {
        UUID auction = win("125.50");
        decline(auction);
        provider.failuresLeft = 1;
        register("pm_2");
        assertThat(last(auction).isSent()).isFalse();
        clock.now = clock.now.plusSeconds(60);

        assertThat(charges.retryUnsentAttempts()).isEqualTo(1);

        assertThat(last(auction).isSent()).isTrue();
        assertThat(List.copyOf(store.attempts.values())).hasSize(2);
    }

    @Test
    void anUnpaidAuctionClosesWithoutASaleAtTheDeadlineAndNotBefore() {
        UUID auction = win("125.50");
        decline(auction);
        screens.changed.clear();

        clock.now = START.plus(DAY).minusMillis(1);
        assertThat(end.closeUnpaidAuctions()).isZero();
        clock.now = START.plus(DAY);
        assertThat(end.closeUnpaidAuctions()).isEqualTo(1);
        assertThat(end.closeUnpaidAuctions()).isZero();

        assertThat(store.unsoldAuctions).containsExactly(auction);
        assertThat(screens.changed).containsExactly(auction);
        assertThat(screens.insideTransaction).isFalse();
        register("pm_2");
        assertThat(provider.requests).hasSize(1); // invariant 4: no charge after the end
    }

    /** Invariant 3: the charge started in time, so its answer decides, also after the deadline. */
    @Test
    void aChargeInProgressAtTheDeadlineIsWaitedFor() {
        UUID paid = win("125.50");
        UUID declined = win("200.00");
        decline(paid);
        decline(declined);
        clock.now = START.plus(DAY).minusSeconds(60);
        register("pm_2");
        clock.now = START.plus(DAY).plusSeconds(60);

        assertThat(end.closeUnpaidAuctions()).isZero();
        answer(paid, ProviderEvent.PAYMENT_SUCCEEDED);
        decline(declined);
        assertThat(end.closeUnpaidAuctions()).isEqualTo(1);

        assertThat(store.soldAuctions).containsExactly(paid);
        assertThat(store.unsoldAuctions).containsExactly(declined);
    }

    private UUID win(String amount) {
        return win(amount, SARA);
    }

    private UUID win(String amount, UUID winner) {
        WinningBid bid = new WinningBid(UUID.randomUUID(), UUID.randomUUID(), winner, new BigDecimal(amount));
        store.winningBids.put(bid.auctionId(), bid);
        store.closedAt.put(bid.auctionId(), clock.now);
        charges.chargeWinner(bid.auctionId());
        return bid.auctionId();
    }

    private PaymentAttempt last(UUID auction) {
        return store.findLast(auction).orElseThrow();
    }

    private void decline(UUID auction) {
        answer(auction, ProviderEvent.PAYMENT_FAILED);
    }

    private void answer(UUID auction, String type) {
        PaymentAttempt attempt = last(auction);
        assertThat(payments.confirm(new ProviderEvent("evt_" + UUID.randomUUID(), type, attempt.providerReference(),
                attempt.id(), attempt.amountInCents(), "usd"))).isEqualTo(Confirmation.APPLIED);
    }

    private static SavedCard card(String reference) {
        return new SavedCard("cus_sara", reference);
    }

    /** Sara registers a card and Stripe verifies it. */
    private Confirmation register(String card) {
        startRegistration(card, clock.now.plusMillis(cards.registrations.size()));
        return verified(card);
    }

    private void startRegistration(String card, Instant startedAt) {
        store.transactions.inTransaction(() -> {
            cards.save(new CardRegistration(UUID.randomUUID(), SARA, "cus_sara", "seti_" + card, startedAt));
            return null;
        });
    }

    private Confirmation verified(String card) {
        return newCards.verify(new CardEvent("evt_" + UUID.randomUUID(), CardEvent.CARD_VERIFIED, "seti_" + card,
                "cus_sara", card));
    }

    private static final class MovingClock extends Clock {

        Instant now = START;

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
