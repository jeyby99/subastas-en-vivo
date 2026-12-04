package com.liveauctions.api.auction.domain;

import java.util.UUID;

/** The public data of the user who sells the item. */
public record Seller(UUID id, String name, String city) {
}