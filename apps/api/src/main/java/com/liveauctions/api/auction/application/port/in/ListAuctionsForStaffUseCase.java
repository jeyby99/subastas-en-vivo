package com.liveauctions.api.auction.application.port.in;

import java.util.List;

/** Every auction with its people and its payment, newest first, for the staff (GPW-146). */
public interface ListAuctionsForStaffUseCase {

    /** Pages of 50. The first one is 1; a page after the last one is empty. */
    List<StaffAuction> list(int page);
}
