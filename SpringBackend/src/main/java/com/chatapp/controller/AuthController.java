package com.chatapp.controller;

import com.chatapp.dto.AuthUserResponse;
import com.chatapp.dto.CurrentUserResponse;
import com.chatapp.dto.LoginRequest;
import com.chatapp.dto.SignupRequest;
import com.chatapp.dto.UpdateProfileRequest;
import com.chatapp.entity.User;
import com.chatapp.service.AuthResult;
import com.chatapp.service.AuthService;
import com.chatapp.service.ProfileService;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final Duration COOKIE_LIFETIME = Duration.ofDays(7);

    private final AuthService authService;
    private final ProfileService profileService;
    private final boolean secureCookie;

    public AuthController(
            AuthService authService,
            ProfileService profileService,
            @Value("${app.auth-cookie.secure:true}") boolean secureCookie) {
        this.authService = authService;
        this.profileService = profileService;
        this.secureCookie = secureCookie;
    }

    @GetMapping("/test")
    public Map<String, String> test() {
        return Map.of("message", "Test route");
    }

    @PostMapping("/signup")
    public ResponseEntity<AuthUserResponse> signup(@RequestBody SignupRequest request) {
        AuthResult result = authService.signup(request);
        return ResponseEntity.status(201)
                .header(HttpHeaders.SET_COOKIE, authenticationCookie(result.token()).toString())
                .body(AuthUserResponse.from(result.user()));
    }

    @PostMapping("/login")
    public ResponseEntity<AuthUserResponse> login(@RequestBody LoginRequest request) {
        AuthResult result = authService.login(request);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, authenticationCookie(result.token()).toString())
                .body(AuthUserResponse.from(result.user()));
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, String>> logout(HttpServletResponse response) {
        ResponseCookie expiredCookie = ResponseCookie.from("jwt", "")
                .path("/")
                .maxAge(Duration.ZERO)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, expiredCookie.toString());
        return ResponseEntity.ok(Map.of("message", "Logged out successfully"));
    }

    @GetMapping("/check")
    public CurrentUserResponse check(@AuthenticationPrincipal User user) {
        return CurrentUserResponse.from(user);
    }

    @PutMapping("/update-profile")
    public AuthUserResponse updateProfile(
            @AuthenticationPrincipal User user,
            @RequestBody UpdateProfileRequest request) {
        return profileService.updateProfile(user, request.profilePic());
    }

    private ResponseCookie authenticationCookie(String token) {
        return ResponseCookie.from("jwt", token)
                .httpOnly(true)
                .secure(secureCookie)
                .sameSite("Strict")
                .path("/")
                .maxAge(COOKIE_LIFETIME)
                .build();
    }
}
