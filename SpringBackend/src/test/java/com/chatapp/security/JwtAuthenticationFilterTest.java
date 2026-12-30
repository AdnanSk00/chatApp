package com.chatapp.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.chatapp.entity.User;
import com.chatapp.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

class JwtAuthenticationFilterTest {

    private static final String TEST_SECRET = "test-key-with-at-least-thirty-two-bytes";

    private UserRepository userRepository;
    private JwtAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        userRepository = mock(UserRepository.class);
        filter = new JwtAuthenticationFilter(new JwtService(TEST_SECRET), userRepository);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void identifiesMissingJwtCookie() throws Exception {
        MockHttpServletRequest request = requestWithoutCookie();

        filter.doFilterInternal(request, new MockHttpServletResponse(), emptyChain());

        assertReason(request, JwtAuthenticationFilter.COOKIE_ABSENT);
    }

    @Test
    void identifiesMalformedToken() throws Exception {
        MockHttpServletRequest request = requestWithToken("not.a.jwt");

        filter.doFilterInternal(request, new MockHttpServletResponse(), emptyChain());

        assertReason(request, JwtAuthenticationFilter.TOKEN_MALFORMED);
    }

    @Test
    void identifiesInvalidSignature() throws Exception {
        String token = JWT.create()
                .withClaim("userId", 42)
                .withExpiresAt(Date.from(Instant.now().plus(Duration.ofHours(1))))
                .sign(Algorithm.HMAC256("different-key-with-at-least-thirty-two-bytes"));
        MockHttpServletRequest request = requestWithToken(token);

        filter.doFilterInternal(request, new MockHttpServletResponse(), emptyChain());

        assertReason(request, JwtAuthenticationFilter.SIGNATURE_INVALID);
    }

    @Test
    void identifiesExpiredToken() throws Exception {
        Instant expiredAt = Instant.now().minusSeconds(1);
        String token = JWT.create()
                .withClaim("userId", 42)
                .withIssuedAt(Date.from(expiredAt.minus(Duration.ofDays(7))))
                .withExpiresAt(Date.from(expiredAt))
                .sign(Algorithm.HMAC256(TEST_SECRET));
        MockHttpServletRequest request = requestWithToken(token);

        filter.doFilterInternal(request, new MockHttpServletResponse(), emptyChain());

        assertReason(request, JwtAuthenticationFilter.TOKEN_EXPIRED);
    }

    @Test
    void identifiesMissingUserForValidToken() throws Exception {
        when(userRepository.findById(42)).thenReturn(Optional.empty());
        MockHttpServletRequest request = requestWithToken(new JwtService(TEST_SECRET).issueToken(42));

        filter.doFilterInternal(request, new MockHttpServletResponse(), emptyChain());

        assertReason(request, JwtAuthenticationFilter.USER_NOT_FOUND);
    }

    @Test
    void validCookiePopulatesSecurityContext() throws Exception {
        User user = new User();
        user.setId(42);
        when(userRepository.findById(42)).thenReturn(Optional.of(user));
        MockHttpServletRequest request = requestWithToken(new JwtService(TEST_SECRET).issueToken(42));

        filter.doFilterInternal(request, new MockHttpServletResponse(), emptyChain());

        assertSame(user, SecurityContextHolder.getContext().getAuthentication().getPrincipal());
        assertNull(request.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_REASON_ATTRIBUTE));
    }

    private MockHttpServletRequest requestWithoutCookie() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/messages/chats");
        return request;
    }

    private MockHttpServletRequest requestWithToken(String token) {
        MockHttpServletRequest request = requestWithoutCookie();
        request.setCookies(new Cookie("jwt", token));
        return request;
    }

    private FilterChain emptyChain() {
        return (request, response) -> {};
    }

    private void assertReason(MockHttpServletRequest request, String expectedReason) {
        assertEquals(expectedReason, request.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_REASON_ATTRIBUTE));
    }
}
