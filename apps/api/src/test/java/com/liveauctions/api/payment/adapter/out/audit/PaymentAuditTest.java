package com.liveauctions.api.payment.adapter.out.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.liveauctions.api.auction.application.port.out.AuditTrail;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.AuctionStatus;
import com.liveauctions.api.auction.domain.AuditEvent;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.Seller;
import com.liveauctions.api.payment.domain.PaymentStatus;
import com.liveauctions.api.payment.domain.PaymentStep;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** GPW-149, criterion 9: two quick changes stay two events, and a failure never reaches the payment. */
class PaymentAuditTest {

    private static final Instant NOW = Instant.parse("2026-12-28T15:00:00Z");
    private static final UUID BID = UUID.randomUUID();
    private static final Auction AUCTION = new Auction(UUID.randomUUID(), new Seller(UUID.randomUUID(), "Ana", "Quito"),
            "Vintage camera", null, Category.CAMERAS, null, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ONE, 1, null,
            BID, AuctionStatus.CLOSED, NOW, 4, NOW);

    /** The queue of the trail: nobody writes it, as when its thread is late. */
    private final List<AuditEvent> queue = new ArrayList<>();
    private final AuditTrail trail = new AuditTrail() {
        @Override
        public void add(AuditEvent event) {
            queue.add(event);
        }

        @Override
        public List<AuditEvent> read(UUID auctionId) {
            return queue;
        }
    };

    @Test
    void theEventsHaveTheStatusOfTheMomentOfTheCall() {
        List<PaymentStep> table = new ArrayList<>(List.of(step(1, PaymentStatus.PENDING)));
        PaymentAudit audit = new PaymentAudit(id -> AUCTION, id -> List.copyOf(table), trail);

        audit.paymentChanged(AUCTION.id());
        table.set(0, step(1, PaymentStatus.FAILED));
        table.add(step(2, PaymentStatus.PENDING));
        audit.paymentChanged(AUCTION.id());

        assertThat(queue).extracting(event -> event.detail().get("attempt") + " " + event.detail().get("status"))
                .containsExactly("1 PENDING", "1 FAILED", "2 PENDING");
        assertThat(queue).extracting(AuditEvent::id).doesNotHaveDuplicates();
    }

    @Test
    void aReadThatFailsDoesNotReachThePayment() {
        PaymentAudit audit = new PaymentAudit(id -> AUCTION, id -> {
            throw new IllegalStateException("simulated");
        }, trail);

        assertThatCode(() -> audit.paymentChanged(AUCTION.id())).doesNotThrowAnyException();
        assertThat(queue).isEmpty();
    }

    private static PaymentStep step(int attempt, PaymentStatus status) {
        return new PaymentStep(BID, attempt, status, new BigDecimal("125.50"), NOW);
    }
}
