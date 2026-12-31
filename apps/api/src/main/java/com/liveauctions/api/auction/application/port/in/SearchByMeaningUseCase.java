package com.liveauctions.api.auction.application.port.in;

import com.liveauctions.api.auction.domain.Auction;
import java.util.List;
import java.util.UUID;

/** Finds open auctions by what they mean, not by their words (GPW-153). */
public interface SearchByMeaningUseCase {

    /**
     * Ten at most, the closest first.
     *
     * @param userId who searches. It is only for the limits: the provider never receives it
     */
    List<Auction> search(UUID userId, String text);
}
