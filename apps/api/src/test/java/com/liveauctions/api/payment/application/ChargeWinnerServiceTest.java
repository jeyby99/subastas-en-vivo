package com.liveauctions.api.payment.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.payment.domain.PaymentAttempt;
import com.liveauctions.api.payment.domain.PaymentRequest;
import com.liveauctions.api.payment.domain.PaymentStatus;
import com.liveauctions.api.payment.domain.SavedCard;
import com.liveauctions.api.payment.domain.WinningBid;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * GPW-133, criteria 1, 7 and 8: who is charged, for how much, and how a failed call is retried. GPW-237,
 * criteria 6, 7 and 10: on which card.
 */
class ChargeWinnerServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-08T15:00:00Z");

    private final InMemoryPayments store = new InMemoryPayments();
    private final InMemoryPayments.SimulatedProvider provider = new InMemoryPayments.SimulatedProvider(store);
    private final InMemoryCards cards = new InMemoryCards(store.transactions);
    private final InMemoryPayments.RecordingAlerts alerts = new InMemoryPayments.RecordingAlerts(store);
    private final ChargeWinnerService service = new ChargeWinnerService(store, cards, provider, alerts,
            store.transactions, Clock.fixed(NOW, ZoneOffset.UTC));

    private WinningBid closedWithWinner(String finalPrice) {
        WinningBid winningBid = new WinningBid(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                new BigDecimal(finalPrice));
        store.winningBids.put(winningBid.auctionId(), winningBid);
        store.closedAt.put(winningBid.auctionId(), NOW.minusSeconds(60));
        return winningBid;
    }

    @Test
    void chargesTheWinningBidForTheFinalPriceStoredByTheServer() {
        WinningBid winningBid = closedWithWinner("125.50");

        service.chargeWinner(winningBid.auctionId());

        PaymentAttempt attempt = store.only();
        assertThat(attempt.bidId()).isEqualTo(winningBid.bidId());
        assertThat(attempt.amount()).isEqualByComparingTo("125.50");
        assertThat(attempt.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(provider.requests).singleElement().satisfies(request -> {
            assertThat(request.amountInCents()).isEqualTo(12_550L);
            assertThat(request.currency()).isEqualTo("usd");
            assertThat(request.auctionId()).isEqualTo(winningBid.auctionId());
            assertThat(request.idempotencyKey()).isEqualTo(attempt.id().toString());
        });
        assertThat(store.only().providerReference()).isEqualTo("pi_sim_" + attempt.id());
    }

    @Test
    void anAuctionWithoutAWinningBidToChargeIsNeverCharged() {
        // Open, closed without a winner, or already SOLD: the store has no winning bid for it.
        UUID auctionWithoutWinner = UUID.randomUUID();

        service.chargeWinner(auctionWithoutWinner);

        assertThat(store.attempts).isEmpty();
        assertThat(provider.requests).isEmpty();
    }

    @Test
    void theAttemptIsSavedBeforeTheProviderIsCalledAndOutsideAnyTransaction() {
        WinningBid winningBid = closedWithWinner("120.00");

        service.chargeWinner(winningBid.auctionId());

        // The simulator throws if either rule is broken; here it simply recorded the call.
        assertThat(provider.requests).hasSize(1);
    }

    @Test
    void chargingTwiceNeverCreatesASecondAttemptOrASecondCharge() {
        WinningBid winningBid = closedWithWinner("120.00");

        service.chargeWinner(winningBid.auctionId());
        service.chargeWinner(winningBid.auctionId());

        assertThat(store.attempts).hasSize(1);
        assertThat(provider.requests).hasSize(1);
    }

    @Test
    void aFailedCallLeavesTheAttemptPendingAndTheRetryUsesTheSameKey() {
        WinningBid winningBid = closedWithWinner("120.00");
        provider.failuresLeft = 1;

        service.chargeWinner(winningBid.auctionId());

        PaymentAttempt unsent = store.only();
        assertThat(unsent.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(unsent.isSent()).isFalse();

        store.makeOlder(unsent.id(), NOW.minus(ChargeWinnerService.RETRY_AFTER).minusSeconds(1));
        int sent = service.retryUnsentAttempts();

        assertThat(sent).isEqualTo(1);
        assertThat(provider.requests).extracting(PaymentRequest::idempotencyKey)
                .containsExactly(unsent.id().toString(), unsent.id().toString());
        assertThat(store.only().providerReference()).isEqualTo("pi_sim_" + unsent.id());
        assertThat(service.retryUnsentAttempts()).isZero();
    }

    @Test
    void anAttemptRefusedForGoodKeepsTheReasonAndIsNotRetried() {
        WinningBid winningBid = closedWithWinner("120.00");
        provider.refuseForGood = true;

        service.chargeWinner(winningBid.auctionId());

        PaymentAttempt refused = store.only();
        assertThat(refused.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(refused.isSent()).isFalse();
        assertThat(store.sendErrors).containsEntry(refused.id(), "HTTP 400 parameter_unknown");

        store.makeOlder(refused.id(), NOW.minus(ChargeWinnerService.RETRY_AFTER).minusSeconds(1));
        assertThat(service.retryUnsentAttempts()).isZero();
        assertThat(provider.requests).hasSize(1);
    }

    @Test
    void anAttemptOlderThanTheMemoryOfTheProviderIsNeverSentAgain() {
        // Stripe may have charged it and lost the answer; after 24 h it no longer recognises the key.
        WinningBid winningBid = closedWithWinner("120.00");
        provider.failuresLeft = 1;
        service.chargeWinner(winningBid.auctionId());
        PaymentAttempt unsent = store.only();
        store.makeOlder(unsent.id(), NOW.minus(Duration.ofHours(24)));

        assertThat(service.retryUnsentAttempts()).isZero();
        service.chargeWinner(winningBid.auctionId());

        assertThat(provider.requests).hasSize(1);
        assertThat(store.only().status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(store.sendErrors.get(unsent.id())).contains("check it in the provider");
    }

    /** GPW-91, criterion 3: the two failures that no retry fixes. */
    @Test
    void anAttemptRefusedForGoodTellsTheTeamOnce() {
        WinningBid winningBid = closedWithWinner("120.00");
        provider.refuseForGood = true;

        service.chargeWinner(winningBid.auctionId());
        UUID refused = store.only().id();
        store.makeOlder(refused, NOW.minus(ChargeWinnerService.RETRY_AFTER).minusSeconds(1));
        service.retryUnsentAttempts();

        assertThat(alerts.reasons).containsExactly(Map.entry(refused, List.of("HTTP 400 parameter_unknown")));
        assertThat(alerts.insideTransaction).isFalse();
    }

    @Test
    void anAttemptThatIsTooOldTellsTheTeamOnce() {
        WinningBid winningBid = closedWithWinner("120.00");
        provider.failuresLeft = 1;
        service.chargeWinner(winningBid.auctionId());
        UUID unsent = store.only().id();
        assertThat(alerts.reasons).as("a failure that is retried is not an alert").isEmpty();

        store.makeOlder(unsent, NOW.minus(Duration.ofHours(24)));
        service.retryUnsentAttempts();
        service.retryUnsentAttempts();

        assertThat(alerts.reasons).containsExactly(Map.entry(unsent, List.of(ChargeWinnerService.TOO_OLD)));
        assertThat(alerts.insideTransaction).isFalse();
    }

    @Test
    void anAttemptTheProviderStillRemembersIsSentAgain() {
        WinningBid winningBid = closedWithWinner("120.00");
        provider.failuresLeft = 1;
        service.chargeWinner(winningBid.auctionId());
        store.makeOlder(store.only().id(), NOW.minus(Duration.ofHours(22)));

        assertThat(service.retryUnsentAttempts()).isEqualTo(1);
        assertThat(store.sendErrors).isEmpty();
    }

    @Test
    void aRetryableFailureRecordsNoReason() {
        WinningBid winningBid = closedWithWinner("120.00");
        provider.failuresLeft = 1;

        service.chargeWinner(winningBid.auctionId());

        assertThat(store.sendErrors).isEmpty();
    }

    @Test
    void theRetryLeavesAnAttemptThatMayStillBeOnItsWay() {
        WinningBid winningBid = closedWithWinner("120.00");
        provider.failuresLeft = 1;
        service.chargeWinner(winningBid.auctionId());

        assertThat(service.retryUnsentAttempts()).isZero();
        assertThat(provider.requests).hasSize(1);
    }

    @Test
    void aWinnerWithoutASavedAttemptIsChargedByTheNextRetry() {
        // The API stopped between the close and the first save: the auction has a winner and no attempt.
        WinningBid winningBid = closedWithWinner("120.00");

        assertThat(service.retryUnsentAttempts()).isEqualTo(1);

        assertThat(store.only().bidId()).isEqualTo(winningBid.bidId());
        assertThat(store.only().isSent()).isTrue();
        assertThat(service.retryUnsentAttempts()).isZero();
        assertThat(provider.requests).hasSize(1);
    }

    @Test
    void theRetryLeavesAWinnerWhoseChargeMayBeOnItsWayOrThatClosedLongAgo() {
        WinningBid justClosed = closedWithWinner("120.00");
        store.closedAt.put(justClosed.auctionId(), NOW.minusSeconds(5));
        WinningBid closedWithPaymentsOff = closedWithWinner("130.00");
        store.closedAt.put(closedWithPaymentsOff.auctionId(),
                NOW.minus(ChargeWinnerService.MISSING_ATTEMPT_WINDOW).minusSeconds(1));

        assertThat(service.retryUnsentAttempts()).isZero();
        assertThat(store.attempts).isEmpty();
    }

    @Test
    void theWinnerPaysWithTheirOwnCardInUse() {
        WinningBid winningBid = closedWithWinner("120.00");
        cards.addVerifiedCard(UUID.randomUUID(), new SavedCard("cus_other", "pm_other"), NOW);
        cards.addVerifiedCard(winningBid.bidderId(), new SavedCard("cus_sara", "pm_second"), NOW.minusSeconds(60));
        cards.addVerifiedCard(winningBid.bidderId(), new SavedCard("cus_sara", "pm_first"), NOW.minusSeconds(120));

        service.chargeWinner(winningBid.auctionId());

        SavedCard expected = new SavedCard("cus_sara", "pm_second");
        assertThat(store.only().card()).isEqualTo(expected);
        assertThat(provider.requests).extracting(PaymentRequest::card).containsExactly(expected);
    }

    @Test
    void aWinnerWithoutAVerifiedCardKeepsNoCardInTheAttempt() {
        WinningBid winningBid = closedWithWinner("120.00");

        service.chargeWinner(winningBid.auctionId());

        assertThat(store.only().card()).isNull();
        assertThat(provider.requests).singleElement().satisfies(request -> assertThat(request.card()).isNull());
    }

    @Test
    void theRetryUsesTheFirstCardEvenIfTheWinnerChangedIt() {
        WinningBid winningBid = closedWithWinner("120.00");
        SavedCard first = new SavedCard("cus_sara", "pm_first");
        cards.addVerifiedCard(winningBid.bidderId(), first, NOW.minusSeconds(60));

        assertTheRetryRepeatsTheRequest(winningBid, first);
    }

    @Test
    void theRetryOfAChargeWithoutACardStaysWithoutItEvenIfTheWinnerRegistersOne() {
        assertTheRetryRepeatsTheRequest(closedWithWinner("120.00"), null);
    }

    /** The first call fails, the winner verifies a new card, and the retry runs. */
    private void assertTheRetryRepeatsTheRequest(WinningBid winningBid, SavedCard expected) {
        provider.failuresLeft = 1;
        service.chargeWinner(winningBid.auctionId());
        cards.addVerifiedCard(winningBid.bidderId(), new SavedCard("cus_sara", "pm_new"), NOW);
        store.makeOlder(store.only().id(), NOW.minus(ChargeWinnerService.RETRY_AFTER).minusSeconds(1));

        assertThat(service.retryUnsentAttempts()).isEqualTo(1);

        assertThat(provider.requests).hasSize(2);
        assertThat(provider.requests.get(1)).isEqualTo(provider.requests.get(0));
        assertThat(provider.requests.get(1).card()).isEqualTo(expected);
    }

    @Test
    void withoutAProviderTheAuctionClosesAndNothingIsSaved() {
        WinningBid winningBid = closedWithWinner("120.00");
        provider.enabled = false;

        service.chargeWinner(winningBid.auctionId());

        assertThat(store.attempts).isEmpty();
        assertThat(provider.requests).isEmpty();
        assertThat(service.retryUnsentAttempts()).isZero();
    }
}
