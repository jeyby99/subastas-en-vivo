package com.liveauctions.api.user.adapter.out.security;

import com.liveauctions.api.user.application.port.out.TokenIssuer;
import com.liveauctions.api.user.domain.Role;
import com.liveauctions.api.user.domain.UserAccount;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

/** Signs a short-lived JWT (HS256) with the user id as subject and the roles as a claim. */
@Component
class JwtTokenIssuer implements TokenIssuer {

    static final Duration LIFETIME = Duration.ofHours(2);

    private final JwtEncoder encoder;
    private final Clock clock;

    JwtTokenIssuer(JwtEncoder encoder, Clock clock) {
        this.encoder = encoder;
        this.clock = clock;
    }

    @Override
    public String issue(UserAccount account) {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("live-auctions-api")
                .subject(account.id().toString())
                .issuedAt(now)
                .expiresAt(now.plus(LIFETIME))
                .claim("roles", account.roles().stream().map(Role::name).sorted().toList())
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}