package com.liveauctions.api.auction.application.port.in;

import com.liveauctions.api.auction.domain.Auction;
import java.util.List;

/** Finds open auctions by what they mean, not by their words (GPW-153). */
public interface SearchByMeaningUseCase {

    /** Ten at most, the closest first. */
    List<Auction> search(String text);
}
