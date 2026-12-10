package com.liveauctions.api.payment.adapter.in.auction;

import com.liveauctions.api.auction.application.port.out.WinnerPayments;
import com.liveauctions.api.payment.application.port.in.ChargeWinnerUseCase;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Inbound adapter between the two contexts: the closing flow of Bidding (GPW-130) asks Payments to
 * charge the winner (GPW-133), without either knowing the other's insides.
 */
@Component
class ChargeWinnerOnClose implements WinnerPayments {

    private final ChargeWinnerUseCase chargeWinner;

    ChargeWinnerOnClose(ChargeWinnerUseCase chargeWinner) {
        this.chargeWinner = chargeWinner;
    }

    @Override
    public void chargeWinner(UUID auctionId) {
        chargeWinner.chargeWinner(auctionId);
    }
}
