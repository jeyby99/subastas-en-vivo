package com.liveauctions.api.auction.domain;

/** The rules that can reject a bid with a valid amount. Each name is also the code of the API's answer. */
public enum BidRejection {
    AUCTION_CLOSED,
    SELLER_CANNOT_BID,
    BID_TOO_LOW,
    PAYMENT_PENDING,
    CARD_REQUIRED
}
