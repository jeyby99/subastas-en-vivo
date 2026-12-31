package com.liveauctions.api.auction.adapter.out.n8n;

import com.liveauctions.api.auction.application.port.out.ClosingNotices;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.shared.n8n.N8nWebhook;
import com.liveauctions.api.user.application.port.in.CurrentUserUseCase;
import com.liveauctions.api.user.domain.UserAccount;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.DisposableBean;

/** Tells n8n that an auction closed, and its workflow writes the e-mails (GPW-154). */
class N8nClosingNotices implements ClosingNotices, DisposableBean {

    private final N8nWebhook n8n;
    private final CurrentUserUseCase accounts;

    N8nClosingNotices(URI webhook, String token, CurrentUserUseCase accounts, List<Duration> waits) {
        this.n8n = new N8nWebhook(webhook, token, waits);
        this.accounts = accounts;
    }

    @Override
    public void auctionClosed(Auction closed) {
        n8n.call("No e-mails for the close of auction " + closed.id(), () -> noticeOf(closed));
    }

    private ClosedAuctionNotice noticeOf(Auction closed) {
        UserAccount seller = accounts.current(closed.seller().id());
        UserAccount winner = closed.winner() == null ? null : accounts.current(closed.winner().id());
        return ClosedAuctionNotice.of(closed, seller, winner);
    }

    @Override
    public void destroy() throws InterruptedException {
        n8n.close();
    }
}
