package com.liveauctions.api.auction.adapter.out.n8n;

import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.user.domain.UserAccount;
import java.util.regex.Pattern;

/** The JSON that the workflow of n8n reads: the contract is in docs/specs/GPW-154-n8n-emails.md. */
record ClosedAuctionNotice(String event, String auctionId, String title, String outcome, String closedAt,
        String finalPrice, Person seller, Person winner) {

    private static final Pattern LINE_BREAKS = Pattern.compile("[\\p{Cc}\\p{Zl}\\p{Zp}]+");

    record Person(String name, String email) {

        private static Person of(UserAccount account) {
            return new Person(oneLine(account.displayName()), account.email());
        }

        /** Leaves the person out, so a log line can never print an address. */
        @Override
        public String toString() {
            return "Person[]";
        }
    }

    /** Without bids there is no winner, and no final price. */
    static ClosedAuctionNotice of(Auction closed, UserAccount seller, UserAccount winner) {
        return new ClosedAuctionNotice("AUCTION_CLOSED", closed.id().toString(), oneLine(closed.title()),
                winner == null ? "WITHOUT_BIDS" : "WITH_WINNER", closed.closesAt().toString(),
                winner == null ? null : closed.finalPrice().toPlainString(),
                Person.of(seller), winner == null ? null : Person.of(winner));
    }

    /** Users write these texts: a line break could add a false line to the e-mail, such as another price. */
    private static String oneLine(String text) {
        return LINE_BREAKS.matcher(text).replaceAll(" ");
    }
}
