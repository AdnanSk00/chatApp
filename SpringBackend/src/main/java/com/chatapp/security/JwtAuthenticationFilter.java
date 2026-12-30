package com.chatapp.security;

import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.exceptions.JWTDecodeException;
import com.auth0.jwt.exceptions.SignatureVerificationException;
import com.auth0.jwt.exceptions.TokenExpiredException;
import com.chatapp.entity.User;
import com.chatapp.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    public static final String AUTH_ERROR_ATTRIBUTE = JwtAuthenticationFilter.class.getName() + ".authError";
    public static final String AUTH_STATUS_ATTRIBUTE = JwtAuthenticationFilter.class.getName() + ".authStatus";
    public static final String AUTH_FAILURE_REASON_ATTRIBUTE =
            JwtAuthenticationFilter.class.getName() + ".authFailureReason";

    public static final String COOKIE_ABSENT = "cookie_absent";
    public static final String TOKEN_MALFORMED = "token_malformed";
    public static final String SIGNATURE_INVALID = "signature_invalid";
    public static final String TOKEN_EXPIRED = "token_expired";
    public static final String USER_NOT_FOUND = "user_not_found";
    public static final String SECURITY_CONTEXT_NOT_POPULATED = "security_context_not_populated";

    private final JwtService jwtService;
    private final UserRepository userRepository;

    public JwtAuthenticationFilter(JwtService jwtService, UserRepository userRepository) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        Optional<String> token = readJwtCookie(request);
        if (token.isEmpty()) {
            request.setAttribute(AUTH_FAILURE_REASON_ATTRIBUTE, COOKIE_ABSENT);
        } else {
            try {
                Integer userId = jwtService.verify(token.get());
                Optional<User> user = userRepository.findById(userId);
                if (user.isPresent()) {
                    UsernamePasswordAuthenticationToken authentication =
                            UsernamePasswordAuthenticationToken.authenticated(user.get(), null, List.of());
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                    if (SecurityContextHolder.getContext().getAuthentication() == null) {
                        recordAuthenticationFailure(
                                request,
                                "Unauthorized: Authentication context not populated",
                                SECURITY_CONTEXT_NOT_POPULATED);
                    }
                } else {
                    recordAuthenticationFailure(request, "Unauthorized: User not found", USER_NOT_FOUND);
                }
            } catch (TokenExpiredException exception) {
                recordAuthenticationFailure(
                        request, "Unauthorized: Token verification failed", TOKEN_EXPIRED);
            } catch (SignatureVerificationException exception) {
                recordAuthenticationFailure(
                        request, "Unauthorized: Token verification failed", SIGNATURE_INVALID);
            } catch (JWTDecodeException exception) {
                recordAuthenticationFailure(
                        request, "Unauthorized: Token verification failed", TOKEN_MALFORMED);
            } catch (JWTVerificationException exception) {
                recordAuthenticationFailure(
                        request, "Unauthorized: Token verification failed", "token_verification_failed");
            }
        }

        filterChain.doFilter(request, response);
    }

    private void recordAuthenticationFailure(HttpServletRequest request, String message, String reason) {
        request.setAttribute(AUTH_ERROR_ATTRIBUTE, message);
        request.setAttribute(AUTH_STATUS_ATTRIBUTE, HttpServletResponse.SC_UNAUTHORIZED);
        request.setAttribute(AUTH_FAILURE_REASON_ATTRIBUTE, reason);
    }

    private Optional<String> readJwtCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        return Arrays.stream(cookies)
                .filter(cookie -> "jwt".equals(cookie.getName()))
                .map(Cookie::getValue)
                .findFirst();
    }
}
