package io.github.muddasirr.relaydesk.security;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Demo tokens for customers ({@code tickets} scope) or agents ({@code roles: [agent]}). Off unless enabled. */
@RestController
@ConditionalOnProperty(name = "relaydesk.security.dev-tokens", havingValue = "true")
public class DevTokenController {

    private final JwtEncoder encoder;

    public DevTokenController(JwtEncoder encoder) {
        this.encoder = encoder;
    }

    public record TokenRequest(@NotBlank String subject, boolean agent) {}

    @PostMapping("/dev/token")
    Map<String, Object> token(@Valid @RequestBody TokenRequest r) {
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer(LocalJwtConfig.ISSUER).subject(r.subject())
                .issuedAt(now).expiresAt(now.plus(Duration.ofHours(1)))
                .claim("scope", "tickets")
                .claim("roles", r.agent() ? List.of("agent") : List.of())
                .build();
        return Map.of("access_token", encoder.encode(JwtEncoderParameters.from(claims)).getTokenValue(),
                "token_type", "Bearer", "expires_in", 3600);
    }
}
