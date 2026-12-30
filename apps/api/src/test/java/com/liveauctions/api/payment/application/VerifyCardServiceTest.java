package com.liveauctions.api.payment.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.auction.application.port.out.WinnerPayments;
import com.liveauctions.api.payment.application.port.in.ConfirmPaymentUseCase.Confirmation;
import com.liveauctions.api.payment.domain.CardEvent;
import com.liveauctions.api.payment.domain.CardRegistration;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** GPW-237, criteria 2 and 4 and invariant 3: applying the event that verifies a card. */
class VerifyCardServiceTest {

    private static final UUID USER = UUID.randomUUID();
    private static final UUID REGISTRATION = UUID.randomUUID();

    private final InMemoryCards cards = new InMemoryCards();
    private final InMemoryPayments payments = new InMemoryPayments();
    private final VerifyCardService service = new VerifyCardService(cards, cards, cards, payments, payments,
            new PaymentRecovery(payments, cards), WinnerPayments.NONE, auctionId -> { }, cards.transactions,
            Clock.systemUTC());

    @BeforeEach
    void startARegistration() {
        cards.transactions.inTransaction(() -> {
            cards.save(new CardRegistration(REGISTRATION, USER, "cus_sara", "seti_sara", Instant.now()));
            return null;
        });
    }

    private static CardEvent event(String id, String setup, String customer, String card) {
        return new CardEvent(id, CardEvent.CARD_VERIFIED, setup, customer, card);
    }

    @Test
    void theEventSavesTheCardAndVerifiesTheUser() {
        assertThat(service.verify(event("evt_1", "seti_sara", "cus_sara", "pm_1"))).isEqualTo(Confirmation.APPLIED);

        assertThat(cards.verifiedCards).containsEntry(REGISTRATION, "pm_1");
        assertThat(cards.verifiedUsers).containsExactly(USER);
    }

    @Test
    void theSameEventTwiceIsAppliedOnce() {
        CardEvent event = event("evt_1", "seti_sara", "cus_sara", "pm_1");

        assertThat(service.verify(event)).isEqualTo(Confirmation.APPLIED);
        assertThat(service.verify(event)).isEqualTo(Confirmation.DUPLICATE);
    }

    @Test
    void anotherEventOfAVerifiedRegistrationDoesNotChangeItsCard() {
        service.verify(event("evt_1", "seti_sara", "cus_sara", "pm_1"));

        assertThat(service.verify(event("evt_2", "seti_sara", "cus_sara", "pm_2"))).isEqualTo(Confirmation.IGNORED);
        assertThat(cards.verifiedCards).containsEntry(REGISTRATION, "pm_1");
    }

    @Test
    void anUnknownRegistrationAnotherCustomerOrAMissingCardVerifyNobody() {
        assertThat(service.verify(event("evt_1", "seti_other", "cus_sara", "pm_1"))).isEqualTo(Confirmation.IGNORED);
        assertThat(service.verify(event("evt_2", "seti_sara", "cus_luis", "pm_1"))).isEqualTo(Confirmation.IGNORED);
        assertThat(service.verify(event("evt_3", "seti_sara", null, "pm_1"))).isEqualTo(Confirmation.IGNORED);
        assertThat(service.verify(event("evt_4", "seti_sara", "cus_sara", null))).isEqualTo(Confirmation.IGNORED);

        assertThat(cards.verifiedCards).isEmpty();
        assertThat(cards.verifiedUsers).isEmpty();
    }
}
