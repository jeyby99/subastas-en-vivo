package com.liveauctions.api.payment.adapter;

import com.liveauctions.api.auction.application.port.out.Transactions;
import com.liveauctions.api.payment.application.ChargeWinnerService;
import com.liveauctions.api.payment.application.ConfirmPaymentService;
import com.liveauctions.api.payment.application.port.out.AuctionSettlement;
import com.liveauctions.api.payment.application.port.out.PaymentAttempts;
import com.liveauctions.api.payment.application.port.out.PaymentNotifications;
import com.liveauctions.api.payment.application.port.out.PaymentProvider;
import com.liveauctions.api.payment.application.port.out.ProviderEvents;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the framework-free Payments use cases into Spring (GPW-133). */
@Configuration
class PaymentConfiguration {

    @Bean
    ChargeWinnerService chargeWinnerService(PaymentAttempts attempts, PaymentProvider provider,
                                            Transactions transactions, Clock clock) {
        return new ChargeWinnerService(attempts, provider, transactions, clock);
    }

    @Bean
    ConfirmPaymentService confirmPaymentService(ProviderEvents events, PaymentAttempts attempts,
                                                AuctionSettlement settlement, PaymentNotifications notifications,
                                                Transactions transactions, Clock clock) {
        return new ConfirmPaymentService(events, attempts, settlement, notifications, transactions, clock);
    }
}
