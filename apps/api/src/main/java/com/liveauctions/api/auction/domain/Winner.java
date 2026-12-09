package com.liveauctions.api.auction.domain;

import java.util.UUID;

/** The public data of the user whose bid won a closed auction. Never carries the e-mail. */
public record Winner(UUID id, String displayName) {
}
