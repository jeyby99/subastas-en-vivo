package com.liveauctions.api.auction.application.port.out;

import com.liveauctions.api.auction.application.port.in.StaffAuction;
import java.util.List;

/** Reads the auctions of the staff view, newest first. */
public interface StaffAuctions {

    List<StaffAuction> newestFirst(long offset, int limit);
}
