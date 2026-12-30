package com.liveauctions.api.user.adapter.in.web;

import com.liveauctions.api.user.application.port.in.Session;
import com.liveauctions.api.user.domain.PendingPayment;
import java.util.List;

/** The contract's Session schema: the JWT and the signed-in user. */
record SessionResponse(String token, UserResponse user) {

    static SessionResponse from(Session session, List<PendingPayment> pendingPayments) {
        return new SessionResponse(session.token(), UserResponse.from(session.user(), pendingPayments));
    }
}