package com.liveauctions.api.user.adapter.out.persistence;

import com.liveauctions.api.payment.application.port.out.CardVerifications;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The Payments context verified a card: users.card_verified becomes true, in the same transaction (GPW-237). */
@Component
class CardVerificationsAdapter implements CardVerifications {

    private final UserAccountJpaRepository users;

    CardVerificationsAdapter(UserAccountJpaRepository users) {
        this.users = users;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void markCardVerified(UUID userId) {
        users.markCardVerified(userId);
    }
}
