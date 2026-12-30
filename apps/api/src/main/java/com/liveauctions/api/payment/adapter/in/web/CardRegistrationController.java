package com.liveauctions.api.payment.adapter.in.web;

import com.liveauctions.api.payment.application.port.in.RegisterCardUseCase;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Starts the registration of the signed-in user's card (GPW-237). It takes no body: no card data comes here. */
@RestController
class CardRegistrationController {

    private final RegisterCardUseCase registerCard;

    CardRegistrationController(RegisterCardUseCase registerCard) {
        this.registerCard = registerCard;
    }

    @PostMapping("/api/payments/card-registrations")
    @ResponseStatus(HttpStatus.CREATED)
    CardRegistrationResponse start(@AuthenticationPrincipal Jwt jwt) {
        return CardRegistrationResponse.from(registerCard.start(UUID.fromString(jwt.getSubject())));
    }
}
