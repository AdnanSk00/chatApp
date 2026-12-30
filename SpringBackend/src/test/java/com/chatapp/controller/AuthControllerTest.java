package com.chatapp.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.auth0.jwt.exceptions.JWTVerificationException;
import com.chatapp.config.SecurityConfig;
import com.chatapp.dto.AuthUserResponse;
import com.chatapp.dto.SignupRequest;
import com.chatapp.dto.LoginRequest;
import com.chatapp.entity.User;
import com.chatapp.exception.AuthExceptionHandler;
import com.chatapp.repository.UserRepository;
import com.chatapp.security.JwtAuthenticationFilter;
import com.chatapp.security.JwtService;
import com.chatapp.service.AuthResult;
import com.chatapp.service.AuthService;
import com.chatapp.service.ProfileService;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockCookie;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.mockito.ArgumentCaptor;
import org.springframework.security.web.SecurityFilterChain;

@WebMvcTest(AuthController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class, AuthExceptionHandler.class})
@TestPropertySource(properties = {
        "app.jwt.secret=test-key-with-at-least-thirty-two-bytes",
        "app.client-url=http://localhost:5173",
        "app.auth-cookie.secure=false"
})
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FilterRegistrationBean<JwtAuthenticationFilter> jwtFilterRegistration;

    @Autowired
    private SecurityFilterChain securityFilterChain;

    @Autowired
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private ProfileService profileService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @Test
    void signupReturnsCreatedUserAndHttpOnlyCookie() throws Exception {
        when(authService.signup(any())).thenReturn(new AuthResult(user(), "signed.token.value"));

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Taylor Person","email":"person@example.com","password":"secret1"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.fullName").value("Taylor Person"))
                .andExpect(jsonPath("$.email").value("person@example.com"))
                .andExpect(jsonPath("$.profilePic").value(""))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(result -> {
                    String cookie = result.getResponse().getHeader("Set-Cookie");
                    assertNotNull(cookie);
                    assertTrue(cookie.contains("jwt=signed.token.value"));
                    assertTrue(cookie.contains("Path=/"));
                    assertTrue(cookie.contains("HttpOnly"));
                    assertTrue(cookie.contains("SameSite=Strict"));
                    assertTrue(cookie.contains("Max-Age=604800"));
                    assertFalse(cookie.contains("Secure"));
                });
    }

    @Test
    void profileUpdateRequiresAuthentication() throws Exception {
        mockMvc.perform(put("/api/auth/update-profile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"profilePic\":\"data:image/png;base64,AAAA\"}"))
                .andExpect(status().isUnauthorized());

        verify(profileService, never()).updateProfile(any(), any());
    }

    @Test
    void profileUpdateUsesAuthenticatedPrincipalAndIgnoresClientUserId() throws Exception {
        User authenticatedUser = user();
        String imageData = "data:image/png;base64,AAAA";
        when(jwtService.verify("valid-token")).thenReturn(42);
        when(userRepository.findById(42)).thenReturn(Optional.of(authenticatedUser));
        when(profileService.updateProfile(authenticatedUser, imageData))
                .thenReturn(new AuthUserResponse(
                        42, "Taylor Person", "person@example.com",
                        "https://res.cloudinary.com/demo/image/upload/profile.png"));

        mockMvc.perform(put("/api/auth/update-profile")
                        .cookie(new MockCookie("jwt", "valid-token"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"profilePic":"data:image/png;base64,AAAA","userId":999}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.profilePic")
                        .value("https://res.cloudinary.com/demo/image/upload/profile.png"))
                .andExpect(jsonPath("$.password").doesNotExist());

        verify(profileService).updateProfile(authenticatedUser, imageData);
    }

    @Test
    void signupAcceptsNumericPasswordValuesLikeNode() throws Exception {
        when(authService.signup(any())).thenReturn(new AuthResult(user(), "signed.token.value"));

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Taylor Person","email":"person@example.com","password":123456}
                                """))
                .andExpect(status().isCreated());

        ArgumentCaptor<SignupRequest> requestCaptor = ArgumentCaptor.forClass(SignupRequest.class);
        verify(authService).signup(requestCaptor.capture());
        assertEquals("123456", requestCaptor.getValue().password());
    }

    @Test
    void loginReturnsUserAndCookie() throws Exception {
        when(authService.login(any())).thenReturn(new AuthResult(user(), "login.token.value"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"person@example.com","password":"secret1"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(result -> {
                    String cookie = result.getResponse().getHeader("Set-Cookie");
                    assertNotNull(cookie);
                    assertTrue(cookie.contains("jwt=login.token.value"));
                    assertTrue(cookie.contains("Path=/"));
                    assertTrue(cookie.contains("HttpOnly"));
                    assertTrue(cookie.contains("SameSite=Strict"));
                    assertTrue(cookie.contains("Max-Age=604800"));
                    assertFalse(cookie.contains("Secure"));
                });
    }

    @Test
    void secureCookieSettingEnablesSecureAttribute() {
        when(authService.login(any())).thenReturn(new AuthResult(user(), "login.token.value"));

        AuthController productionController = new AuthController(authService, profileService, true);
        ResponseEntity<?> response = productionController.login(new LoginRequest("person@example.com", "secret1"));

        assertTrue(response.getHeaders().getFirst(HttpHeaders.SET_COOKIE).contains("Secure"));
    }

    @Test
    void localProfileDisablesSecureCookiesForHttp() throws IOException {
        Properties localProfile = new Properties();
        try (InputStream input = getClass().getResourceAsStream("/application-local.properties")) {
            assertNotNull(input);
            localProfile.load(input);
        }

        assertEquals("false", localProfile.getProperty("app.auth-cookie.secure"));
    }

    @Test
    void jwtFilterRunsOnlyInsideSpringSecurityChain() {
        assertFalse(jwtFilterRegistration.isEnabled());
        assertTrue(securityFilterChain.getFilters().contains(jwtAuthenticationFilter));
    }

    @Test
    void logoutClearsCookie() throws Exception {
        mockMvc.perform(post("/api/auth/logout"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Logged out successfully"))
                .andExpect(result -> {
                    String cookie = result.getResponse().getHeader("Set-Cookie");
                    assertNotNull(cookie);
                    assertTrue(cookie.contains("jwt="));
                    assertTrue(cookie.contains("Path=/"));
                    assertTrue(cookie.contains("Max-Age=0"));
                });
    }

    @Test
    void missingJwtCannotAccessCurrentUser() throws Exception {
        mockMvc.perform(get("/api/auth/check"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Unauthorized: No token provided"));
    }

    @Test
    void invalidJwtCannotAccessCurrentUser() throws Exception {
        doThrow(new JWTVerificationException("invalid"))
                .when(jwtService).verify("invalid-token");

        mockMvc.perform(get("/api/auth/check").cookie(new MockCookie("jwt", "invalid-token")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Unauthorized: Token verification failed"));
    }

    @Test
    void validJwtReturnsCurrentUserWithoutPassword() throws Exception {
        when(jwtService.verify("valid-token")).thenReturn(42);
        when(userRepository.findById(42)).thenReturn(Optional.of(user()));

        mockMvc.perform(get("/api/auth/check").cookie(new MockCookie("jwt", "valid-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.fullName").value("Taylor Person"))
                .andExpect(jsonPath("$.archivedChats[0]").value(9))
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    @Test
    void corsAllowsOnlyConfiguredFrontendOriginWithCredentials() throws Exception {
        mockMvc.perform(options("/api/auth/signup")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "content-type"))
                .andExpect(status().isOk())
                .andExpect(result -> {
                    assertEquals(
                            "http://localhost:5173",
                            result.getResponse().getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
                    assertEquals(
                            "true",
                            result.getResponse().getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));
                });
    }

    @Test
    void corsAllowsCredentialedProfileUpdatePreflight() throws Exception {
        mockMvc.perform(options("/api/auth/update-profile")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PUT")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "content-type"))
                .andExpect(status().isOk())
                .andExpect(result -> {
                    assertEquals(
                            "http://localhost:5173",
                            result.getResponse().getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
                    assertEquals(
                            "true",
                            result.getResponse().getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));
                    assertTrue(result.getResponse()
                            .getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS)
                            .contains("PUT"));
                    assertTrue(result.getResponse()
                            .getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS)
                            .toLowerCase()
                            .contains("content-type"));
                });
    }

    private User user() {
        User user = new User();
        user.setId(42);
        user.setFullName("Taylor Person");
        user.setEmail("person@example.com");
        user.setPassword("bcrypt-hash-not-for-response");
        user.setProfilePic("");
        user.setArchivedChats(List.of(9));
        return user;
    }
}
