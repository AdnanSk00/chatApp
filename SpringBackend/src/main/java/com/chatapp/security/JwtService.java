package com.chatapp.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class JwtService {

    private static final Duration TOKEN_LIFETIME = Duration.ofDays(7);
    private final Algorithm algorithm;
    private final JWTVerifier verifier;

    public JwtService(@Value("${app.jwt.secret}") String secret) {
        byte[] secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length < 32) {
            throw new IllegalStateException("JWT_SECRET must be at least 32 UTF-8 bytes for HS256");
        }
        algorithm = Algorithm.HMAC256(secretBytes);
        verifier = JWT.require(algorithm).build();
    }

    public String issueToken(Integer userId) {
        Instant issuedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        return JWT.create()
                .withClaim("userId", userId)
                .withIssuedAt(Date.from(issuedAt))
                .withExpiresAt(Date.from(issuedAt.plus(TOKEN_LIFETIME)))
                .sign(algorithm);
    }

    public Integer verify(String token) {
        Integer userId = verifier.verify(token).getClaim("userId").asInt();
        if (userId == null || userId < 1) {
            throw new JWTVerificationException("Token is missing a valid userId claim");
        }
        return userId;
    }
}
