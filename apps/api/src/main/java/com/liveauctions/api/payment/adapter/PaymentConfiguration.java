package com.liveauctions.api.payment.adapter;

import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.auction.application.port.out.WinnerPayments;
import com.liveauctions.api.payment.application.CardBeforeBid;
import com.liveauctions.api.payment.application.ChargeWinnerService;
import com.liveauctions.api.payment.application.ConfirmPaymentService;
import com.liveauctions.api.payment.application.EndRecoveryService;
import com.liveauctions.api.payment.application.PaymentRecovery;
import com.liveauctions.api.payment.application.RegisterCardService;
import com.liveauctions.api.payment.application.VerifyCardService;
import com.liveauctions.api.payment.application.port.out.AuctionSettlement;
import com.liveauctions.api.payment.application.port.out.CardProvider;
import com.liveauctions.api.payment.application.port.out.CardVerifications;
import com.liveauctions.api.payment.application.port.out.DeclineNotices;
import com.liveauctions.api.payment.application.port.out.PaymentAlerts;
import com.liveauctions.api.payment.application.port.out.PaymentAttempts;
import com.liveauctions.api.payment.application.port.out.PaymentCards;
import com.liveauctions.api.payment.application.port.out.PaymentNotifications;
import com.liveauctions.api.payment.application.port.out.PaymentProvider;
import com.liveauctions.api.payment.application.port.out.ProviderEvents;
import java.time.Clock;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/** Wires the framework-free Payments use cases into Spring (GPW-133). */
@Configuration
class PaymentConfiguration {

    @Bean
    ChargeWinnerService chargeWinnerService(PaymentAttempts attempts, PaymentCards cards, PaymentProvider provider,
                                            PaymentAlerts alerts, Transactions transactions, Clock clock) {
        return new ChargeWinnerService(attempts, cards, provider, alerts, transactions, clock);
    }

    /** The screens first, then the audit trail (GPW-149). Neither of them throws. */
    @Bean
    @Primary
    PaymentNotifications paymentNotifications(@Qualifier("auctionStatusNotifier") PaymentNotifications screens,
                                              @Qualifier("paymentAudit") Optional<PaymentNotifications> audit) {
        return auctionId -> {
            screens.paymentChanged(auctionId);
            audit.ifPresent(trail -> trail.paymentChanged(auctionId));
        };
    }

    @Bean
    PaymentRecovery paymentRecovery(PaymentAttempts attempts, PaymentCards cards) {
        return new PaymentRecovery(attempts, cards);
    }

    @Bean
    ConfirmPaymentService confirmPaymentService(ProviderEvents events, PaymentAttempts attempts,
                                                AuctionSettlement settlement, PaymentRecovery recovery,
                                                WinnerPayments charges, PaymentNotifications notifications,
                                                PaymentAlerts alerts, DeclineNotices declines,
                                                Transactions transactions, Clock clock) {
        return new ConfirmPaymentService(events, attempts, settlement, recovery, charges, notifications, alerts,
                declines, transactions, clock);
    }

    @Bean
    EndRecoveryService endRecoveryService(PaymentAttempts attempts, AuctionSettlement settlement,
                                          PaymentNotifications notifications, Transactions transactions,
                                          Clock clock) {
        return new EndRecoveryService(attempts, settlement, notifications, transactions, clock);
    }

    @Bean
    CardBeforeBid cardBeforeBid(CardProvider provider, PaymentCards cards) {
        return new CardBeforeBid(provider, cards);
    }

    @Bean
    RegisterCardService registerCardService(CardProvider provider, PaymentCards cards, Transactions transactions,
                                            Clock clock) {
        return new RegisterCardService(provider, cards, transactions, clock);
    }

    @Bean
    VerifyCardService verifyCardService(ProviderEvents events, PaymentCards cards, CardVerifications verifications,
                                        PaymentAttempts attempts, AuctionSettlement settlement,
                                        PaymentRecovery recovery, WinnerPayments charges,
                                        PaymentNotifications notifications, Transactions transactions, Clock clock) {
        return new VerifyCardService(events, cards, verifications, attempts, settlement, recovery, charges,
                notifications, transactions, clock);
    }
}
