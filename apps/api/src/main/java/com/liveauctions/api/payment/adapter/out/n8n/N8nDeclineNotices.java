package com.liveauctions.api.payment.adapter.out.n8n;

import com.liveauctions.api.auction.application.port.in.CurrentAuctionUseCase;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.payment.application.port.out.DeclineNotices;
import com.liveauctions.api.payment.domain.PaymentAttempt;
import com.liveauctions.api.shared.n8n.N8nWebhook;
import com.liveauctions.api.shared.n8n.Person;
import com.liveauctions.api.user.application.port.in.CurrentUserUseCase;
import com.liveauctions.api.user.domain.UserAccount;
import java.net.URI;
import java.time.Instant;
import org.springframework.beans.factory.DisposableBean;

/** Tells n8n that a charge was declined, and its workflow writes to the winner (GPW-85, criterion 2 of the story). */
class N8nDeclineNotices implements DeclineNotices, DisposableBean {

    /** The JSON that the workflow reads: the contract is in docs/specs/GPW-154-n8n-emails.md. */
    record DeclinedChargeNotice(String event, String auctionId, String attemptId, String title, String amount,
            String deadline, Person winner) {
    }

    private final N8nWebhook n8n;
    private final CurrentAuctionUseCase auctions;
    private final CurrentUserUseCase accounts;

    N8nDeclineNotices(URI webhook, String token, CurrentAuctionUseCase auctions, CurrentUserUseCase accounts) {
        this.n8n = new N8nWebhook(webhook, token, N8nWebhook.WAITS);
        this.auctions = auctions;
        this.accounts = accounts;
    }

    @Override
    public void chargeDeclined(PaymentAttempt attempt, Instant deadline) {
        n8n.call("No e-mail for the declined charge " + attempt.id(), () -> noticeOf(attempt, deadline));
    }

    private DeclinedChargeNotice noticeOf(PaymentAttempt attempt, Instant deadline) {
        Auction auction = auctions.current(attempt.auctionId());
        UserAccount winner = accounts.current(auction.winner().id());
        return new DeclinedChargeNotice("CHARGE_DECLINED", auction.id().toString(), attempt.id().toString(),
                N8nWebhook.oneLine(auction.title()), attempt.amount().toPlainString(), deadline.toString(),
                new Person(winner.displayName(), winner.email()));
    }

    @Override
    public void destroy() throws InterruptedException {
        n8n.close();
    }
}
