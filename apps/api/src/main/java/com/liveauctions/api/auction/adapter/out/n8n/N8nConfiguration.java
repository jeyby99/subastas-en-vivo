package com.liveauctions.api.auction.adapter.out.n8n;

import com.liveauctions.api.auction.application.port.out.ClosingNotices;
import com.liveauctions.api.user.application.port.in.CurrentUserUseCase;
import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Turns the e-mails of n8n on with APP_N8N_WEBHOOK_URL (GPW-154, criterion 8). Without the address the
 * API calls nobody. An address without its token stops the start: n8n would refuse every call.
 */
@Configuration
class N8nConfiguration {

    @Bean
    ClosingNotices n8nClosingNotices(@Value("${app.n8n.webhook-url}") String webhookUrl,
                                     @Value("${app.n8n.webhook-token}") String token,
                                     CurrentUserUseCase accounts) {
        return noticesFor(webhookUrl, token, accounts);
    }

    static ClosingNotices noticesFor(String webhookUrl, String token, CurrentUserUseCase accounts) {
        if (webhookUrl.isBlank()) {
            return ClosingNotices.NONE;
        }
        if (token.isBlank()) {
            throw new IllegalStateException("APP_N8N_WEBHOOK_URL needs APP_N8N_WEBHOOK_TOKEN: see infra/n8n/README.md");
        }
        return new N8nClosingNotices(httpAddress(webhookUrl), token, accounts, N8nClosingNotices.WAITS);
    }

    private static URI httpAddress(String webhookUrl) {
        if (!webhookUrl.matches("https?://\\S+")) {
            throw new IllegalStateException("APP_N8N_WEBHOOK_URL must be an http or https address");
        }
        return URI.create(webhookUrl);
    }
}
