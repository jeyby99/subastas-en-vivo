package com.liveauctions.api.user.domain;

/** What a user may do. Every new account gets BUYER and SELLER; ADMIN is only given by hand. */
public enum Role {
    BUYER,
    SELLER,
    ADMIN
}