package com.liveauctions.api.auction.adapter.out.notifications;

import com.liveauctions.api.auction.application.port.out.ClosingNotices;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Turns the gRPC notices on with APP_NOTIFICATIONS_ADDRESS (GPW-157). Without it the API calls nobody. */
@Configuration
class NotificationsConfiguration {

    @Bean
    ClosingNotices grpcClosingNotices(@Value("${app.notifications.address}") String address) {
        return address.isBlank() ? ClosingNotices.NONE : new GrpcClosingNotices(address);
    }
}
