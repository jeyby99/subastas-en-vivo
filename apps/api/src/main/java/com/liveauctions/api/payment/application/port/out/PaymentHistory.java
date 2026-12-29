package com.liveauctions.api.payment.application.port.out;

import com.liveauctions.api.payment.domain.PaymentStep;
import java.util.List;
import java.util.UUID;

/** Reads the payment attempts of an auction, oldest first. It changes nothing and needs no transaction. */
public interface PaymentHistory {

    List<PaymentStep> of(UUID auctionId);
}
