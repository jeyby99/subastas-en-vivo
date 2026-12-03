package com.liveauctions.api.auction.domain;

/** Life cycle of a bid: the leader is ACCEPTED, a beaten bid becomes OUTBID; WON/LOST when the auction closes. */
public enum BidStatus {
    ACCEPTED, OUTBID, WON, LOST
}