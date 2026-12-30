package com.liveauctions.api.auction.adapter.in.web;

import com.liveauctions.api.auction.application.port.in.ListAuctionsForStaffUseCase;
import com.liveauctions.api.auction.application.port.in.StaffAuction;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Only the staff gets here, with a Keycloak token (StaffSecurityConfiguration, GPW-146). */
@RestController
class StaffAuctionController {

    private final ListAuctionsForStaffUseCase auctions;

    StaffAuctionController(ListAuctionsForStaffUseCase auctions) {
        this.auctions = auctions;
    }

    @GetMapping("/api/admin/auctions")
    List<StaffAuction> list(@RequestParam(defaultValue = "1") int page) {
        return auctions.list(page);
    }
}
