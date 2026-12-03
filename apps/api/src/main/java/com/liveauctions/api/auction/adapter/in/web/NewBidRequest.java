package com.liveauctions.api.auction.adapter.in.web;

import com.liveauctions.api.auction.domain.NewBid;
import java.math.BigDecimal;

/** JSON body of the OpenAPI "NewBid" schema. The key comes from the Idempotency-Key header. */
record NewBidRequest(BigDecimal amount) {

    NewBid toNewBid(String idempotencyKey) {
        return new NewBid(amount, idempotencyKey);
    }
}