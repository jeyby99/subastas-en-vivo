package com.liveauctions.api.auction.adapter.out.n8n;

import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.shared.n8n.N8nWebhook;
import com.liveauctions.api.shared.n8n.Person;
import com.liveauctions.api.user.domain.UserAccount;

/** The JSON that the workflow of n8n reads: the contract is in docs/specs/GPW-154-n8n-emails.md. */
record ClosedAuctionNotice(String event, String auctionId, String title, String outcome, String closedAt,
        String finalPrice, Person seller, Person winner) {

    /** Without bids there is no winner, and no final price. */
    static ClosedAuctionNotice of(Auction closed, UserAccount seller, UserAccount winner) {
        return new ClosedAuctionNotice("AUCTION_CLOSED", closed.id().toString(), N8nWebhook.oneLine(closed.title()),
                winner == null ? "WITHOUT_BIDS" : "WITH_WINNER", closed.closesAt().toString(),
                winner == null ? null : closed.finalPrice().toPlainString(),
                personOf(seller), winner == null ? null : personOf(winner));
    }

    private static Person personOf(UserAccount account) {
        return new Person(account.displayName(), account.email());
    }
}
