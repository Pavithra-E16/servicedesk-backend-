package com.sconex.ticketmanagement.security;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;

import javax.crypto.spec.SecretKeySpec;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;

import com.nimbusds.jose.jwk.source.ImmutableSecret;

import com.sconex.ticketmanagement.common.TimeProvider;
import com.sconex.ticketmanagement.config.AppProperties;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class JwtService {

    private static final String ISSUER = "ticketmanagement";

    private final JwtEncoder encoder;
    private final NimbusJwtDecoder decoder;
    private final AppProperties properties;
    private final TimeProvider time;

    public JwtService(AppProperties properties, TimeProvider time, Environment env, java.time.Clock clock) {
        this.properties = properties;
        this.time = time;
        SecretKeySpec key = new SecretKeySpec(secret(properties.security().jwtSecret(), env), "HmacSHA256");
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        this.decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        JwtTimestampValidator timestamps = new JwtTimestampValidator();
        timestamps.setClock(clock);
        this.decoder.setJwtValidator(new org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator<>(
                timestamps, new JwtIssuerValidator(ISSUER)));
    }

    private static byte[] secret(String configured, Environment env) {
        if (configured != null && configured.getBytes(StandardCharsets.UTF_8).length >= 32) {
            return configured.getBytes(StandardCharsets.UTF_8);
        }
        if (env.acceptsProfiles(Profiles.of("prod")) || (configured != null && !configured.isBlank())) {
            throw new IllegalStateException("JWT_SECRET must be at least 32 bytes");
        }
        log.warn("JWT_SECRET not set: using a random key. Tokens will not survive a restart.");
        byte[] random = new byte[32];
        new SecureRandom().nextBytes(random);
        return random;
    }

    public String createAccessToken(Long userId, String username, String sessionId) {
        Instant now = time.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject(String.valueOf(userId))
                .claim("username", username)
                .claim("sid", sessionId)
                .issuedAt(now)
                .expiresAt(now.plus(properties.security().accessTokenTtl()))
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    /** Throws {@link JwtException} when the signature, issuer or expiry is invalid. */
    public UserPrincipal parse(String token) {
        Jwt jwt = decoder.decode(token);
        return new UserPrincipal(Long.valueOf(jwt.getSubject()), jwt.getClaimAsString("username"),
                jwt.getClaimAsString("sid"));
    }
}
