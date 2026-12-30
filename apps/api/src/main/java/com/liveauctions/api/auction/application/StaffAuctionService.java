package com.liveauctions.api.auction.application;

import com.liveauctions.api.auction.application.port.in.ListAuctionsForStaffUseCase;
import com.liveauctions.api.auction.application.port.in.StaffAuction;
import com.liveauctions.api.auction.application.port.out.StaffAuctions;
import com.liveauctions.api.auction.domain.InvalidAuctionException;
import java.util.List;

/** What the staff can read (GPW-146). It changes nothing. */
public class StaffAuctionService implements ListAuctionsForStaffUseCase {

    private static final int PAGE_SIZE = 50;

    private final StaffAuctions auctions;

    public StaffAuctionService(StaffAuctions auctions) {
        this.auctions = auctions;
    }

    @Override
    public List<StaffAuction> list(int page) {
        if (page < 1) {
            throw new InvalidAuctionException("page", "The first page is 1.");
        }
        return auctions.newestFirst((page - 1L) * PAGE_SIZE, PAGE_SIZE);
    }
}
