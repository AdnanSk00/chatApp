package com.chatapp.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

    private static final String TEST_SECRET = "test-key-with-at-least-thirty-two-bytes";

    @Test
    void issuedTokenUsesUserIdAndSevenDayLifetime() {
        JwtService jwtService = new JwtService(TEST_SECRET);
        Instant beforeIssue = Instant.now();

        String token = jwtService.issueToken(42);
        var decoded = JWT.decode(token);

        assertEquals("HS256", decoded.getAlgorithm());
        assertEquals(42, decoded.getClaim("userId").asInt());
        assertEquals(42, jwtService.verify(token));
        assertTrue(Duration.between(decoded.getIssuedAtAsInstant(), decoded.getExpiresAtAsInstant())
                .compareTo(Duration.ofDays(7)) == 0);
        assertFalse(decoded.getIssuedAtAsInstant().isBefore(beforeIssue.minusSeconds(1)));
    }

    @Test
    void rejectsInvalidToken() {
        JwtService jwtService = new JwtService(TEST_SECRET);

        assertThrows(JWTVerificationException.class, () -> jwtService.verify("not.a.jwt"));
    }

    @Test
    void rejectsExpiredToken() {
        JwtService jwtService = new JwtService(TEST_SECRET);
        Instant expiredAt = Instant.now().minusSeconds(1);
        String expiredToken = JWT.create()
                .withClaim("userId", 42)
                .withIssuedAt(Date.from(expiredAt.minus(Duration.ofDays(7))))
                .withExpiresAt(Date.from(expiredAt))
                .sign(Algorithm.HMAC256(TEST_SECRET.getBytes(StandardCharsets.UTF_8)));

        assertThrows(JWTVerificationException.class, () -> jwtService.verify(expiredToken));
    }

    @Test
    void requiresAtLeastThirtyTwoBytesForHmacKey() {
        IllegalStateException exception =
                assertThrows(IllegalStateException.class, () -> new JwtService("short-secret"));

        assertEquals("JWT_SECRET must be at least 32 UTF-8 bytes for HS256", exception.getMessage());
    }
}
