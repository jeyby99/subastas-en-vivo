package com.liveauctions.api.payment.application.port.out;

import java.util.UUID;

/** Tells the open screens and the audit trail that the payment of an auction changed. Called only after the commit. */
public interface PaymentNotifications {

    void paymentChanged(UUID auctionId);
}
