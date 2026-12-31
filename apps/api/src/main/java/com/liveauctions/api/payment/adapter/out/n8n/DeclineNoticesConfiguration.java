package com.liveauctions.api.payment.adapter.out.n8n;

import com.liveauctions.api.auction.application.port.in.CurrentAuctionUseCase;
import com.liveauctions.api.payment.application.port.out.DeclineNotices;
import com.liveauctions.api.shared.n8n.N8nWebhook;
import com.liveauctions.api.user.application.port.in.CurrentUserUseCase;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Turns the e-mail of a declined charge on with the same address and token as the ones of a close (GPW-154). */
@Configuration
class DeclineNoticesConfiguration {

    @Bean
    DeclineNotices declineNotices(@Value("${app.n8n.webhook-url}") String webhookUrl,
                                  @Value("${app.n8n.webhook-token}") String token,
                                  CurrentAuctionUseCase auctions, CurrentUserUseCase accounts) {
        return N8nWebhook.addressOf(webhookUrl, token)
                .<DeclineNotices>map(webhook -> new N8nDeclineNotices(webhook, token, auctions, accounts))
                .orElse(DeclineNotices.NONE);
    }
}
