package com.liveauctions.api.auction.application.port.out;

import com.liveauctions.api.payment.domain.PaymentStep;
import java.util.List;
import java.util.UUID;

/** Reads the payment attempts of an auction, oldest first. The payment module implements it. */
public interface PaymentHistory {

    List<PaymentStep> of(UUID auctionId);
}
