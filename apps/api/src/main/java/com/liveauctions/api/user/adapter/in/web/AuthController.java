package com.liveauctions.api.user.adapter.in.web;

import com.liveauctions.api.shared.web.ClientAddress;
import com.liveauctions.api.user.application.port.in.CurrentUserUseCase;
import com.liveauctions.api.user.application.port.in.LoginUseCase;
import com.liveauctions.api.user.application.port.in.RegisterUseCase;
import com.liveauctions.api.user.application.port.in.Session;
import com.liveauctions.api.user.domain.InvalidCredentialsException;
import com.liveauctions.api.user.domain.TooManyLoginAttemptsException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Sign-up, sign-in and the signed-in user (contract: /api/auth). */
@RestController
@RequestMapping("/api/auth")
class AuthController {

    private final RegisterUseCase registerUseCase;
    private final LoginUseCase loginUseCase;
    private final CurrentUserUseCase currentUserUseCase;
    private final SignInLimitPerClient signInLimit;

    AuthController(RegisterUseCase registerUseCase, LoginUseCase loginUseCase,
            CurrentUserUseCase currentUserUseCase, SignInLimitPerClient signInLimit) {
        this.registerUseCase = registerUseCase;
        this.loginUseCase = loginUseCase;
        this.currentUserUseCase = currentUserUseCase;
        this.signInLimit = signInLimit;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    SessionResponse register(@RequestBody RegistrationRequest request) {
        return SessionResponse.from(registerUseCase.register(request.toRegistration()), List.of());
    }

    /** The client IP is a web detail, so its limit lives here; the use case limits each email. */
    @PostMapping("/login")
    SessionResponse login(@RequestBody CredentialsRequest request, HttpServletRequest http) {
        String client = ClientAddress.of(http);
        if (signInLimit.isBlocked(client)) {
            throw new TooManyLoginAttemptsException();
        }
        try {
            Session session = loginUseCase.login(request.toCredentials());
            return SessionResponse.from(session, currentUserUseCase.pendingPayments(session.user().id()));
        } catch (InvalidCredentialsException e) {
            signInLimit.recordFailure(client);
            throw e;
        }
    }

    @GetMapping("/me")
    UserResponse me(@AuthenticationPrincipal Jwt jwt) {
        UUID userId = UUID.fromString(jwt.getSubject());
        return UserResponse.from(currentUserUseCase.current(userId), currentUserUseCase.pendingPayments(userId));
    }
}