package com.chatapp.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chatapp.controller.AuthController;
import com.chatapp.controller.MessageController;
import com.chatapp.dto.AuthUserResponse;
import com.chatapp.dto.MessageResponse;
import com.chatapp.entity.User;
import com.chatapp.exception.AuthExceptionHandler;
import com.chatapp.exception.MessageExceptionHandler;
import com.chatapp.repository.UserRepository;
import com.chatapp.security.JwtAuthenticationFilter;
import com.chatapp.security.JwtService;
import com.chatapp.service.AuthResult;
import com.chatapp.service.AuthService;
import com.chatapp.service.MessageService;
import com.chatapp.service.ProfileService;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.SecurityFilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockCookie;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest({AuthController.class, MessageController.class})
@Import({
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        AuthExceptionHandler.class,
        MessageExceptionHandler.class
})
@TestPropertySource(properties = {
        "app.jwt.secret=test-key-with-at-least-thirty-two-bytes",
        "app.client-url=http://localhost:5173",
        "app.auth-cookie.secure=false"
})
class RequestBodySizeLimitMvcTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SecurityFilterChain securityFilterChain;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private ProfileService profileService;

    @MockitoBean
    private MessageService messageService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @Test
    void loginBelowLimitSucceedsAndOversizedLoginReturns413WithCorsHeaders() throws Exception {
        when(authService.login(any())).thenReturn(new AuthResult(user(), "signed.token.value"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"person@example.com\",\"password\":\"secret1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(42));

        String oversized = "{\"email\":\"person@example.com\",\"password\":\"" + "a".repeat(64 * 1024) + "\"}";
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Origin", "http://localhost:5173")
                        .content(oversized))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.message").value("Request body is too large"))
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));

        verify(authService).login(any());
    }

    @Test
    void signupBelowLimitSucceedsAndOversizedSignupReturns413() throws Exception {
        when(authService.signup(any())).thenReturn(new AuthResult(user(), "signed.token.value"));

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Taylor Person\",\"email\":\"person@example.com\",\"password\":\"secret1\"}"))
                .andExpect(status().isCreated());

        String oversized = "{\"fullName\":\"Taylor Person\",\"email\":\"person@example.com\",\"password\":\""
                + "b".repeat(64 * 1024) + "\"}";
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(oversized))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.message").value("Request body is too large"));
    }

    @Test
    void profileUpdateBelowLimitSucceedsAndOversizedProfileReturns413() throws Exception {
        User authenticatedUser = user();
        authenticate(authenticatedUser);
        String image = "data:image/png;base64," + Base64.getEncoder().encodeToString(new byte[64]);
        when(profileService.updateProfile(authenticatedUser, image))
                .thenReturn(new AuthUserResponse(42, "Taylor Person", "person@example.com", "https://example.test/p.png"));

        mockMvc.perform(put("/api/auth/update-profile")
                        .cookie(new MockCookie("jwt", "valid-token"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"profilePic\":\"" + image + "\"}"))
                .andExpect(status().isOk());

        byte[] oversized = ("{\"profilePic\":\"" + "c".repeat(3 * 1024 * 1024) + "\"}")
                .getBytes(StandardCharsets.UTF_8);
        mockMvc.perform(put("/api/auth/update-profile")
                        .cookie(new MockCookie("jwt", "valid-token"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(oversized))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.message").value("Request body is too large"));
    }

    @Test
    void messageSendWithSevenMegabyteDecodedImagePassesTheSizeLimitAndOversizedSendReturns413() throws Exception {
        User authenticatedUser = user();
        authenticate(authenticatedUser);
        byte[] image = new byte[7 * 1024 * 1024];
        String imageData = "data:image/png;base64," + Base64.getEncoder().encodeToString(image);
        String body = "{\"text\":\"photo\",\"image\":\"" + imageData + "\"}";
        when(messageService.sendTextMessage(any(), any(), any()))
                .thenReturn(new MessageResponse(9, 42, 2, "photo", "https://example.test/i.png", null, null));

        mockMvc.perform(post("/api/messages/send/2")
                        .cookie(new MockCookie("jwt", "valid-token"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());

        byte[] oversized = new byte[11 * 1024 * 1024 + 1];
        Arrays.fill(oversized, (byte) 'x');
        mockMvc.perform(post("/api/messages/send/2")
                        .cookie(new MockCookie("jwt", "valid-token"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(oversized))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.message").value("Request body is too large"))
                .andExpect(jsonPath("$.error").doesNotExist());
    }

    @Test
    void oversizedUnauthenticatedProtectedRequestsReturn401WithoutReadingTheBody() throws Exception {
        for (boolean unknownLength : new boolean[] {false, true}) {
            for (String[] target : new String[][] {
                    {"PUT", "/api/auth/update-profile"},
                    {"POST", "/api/messages/send/2"}
            }) {
                int limit = target[1].equals("/api/auth/update-profile")
                        ? 3 * 1024 * 1024
                        : 11 * 1024 * 1024;
                byte[] oversized = new byte[limit + 1];
                Arrays.fill(oversized, (byte) 's');
                AtomicInteger bodyAccesses = new AtomicInteger();

                var builder = target[0].equals("PUT") ? put(target[1]) : post(target[1]);
                String response = mockMvc.perform(builder
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(oversized)
                                .with(request -> {
                                    MockHttpServletRequest tracked = org.mockito.Mockito.spy(request);
                                    org.mockito.Mockito.doAnswer(invocation -> {
                                        bodyAccesses.incrementAndGet();
                                        return invocation.callRealMethod();
                                    }).when(tracked).getInputStream();
                                    try {
                                        org.mockito.Mockito.doAnswer(invocation -> {
                                            bodyAccesses.incrementAndGet();
                                            return invocation.callRealMethod();
                                        }).when(tracked).getReader();
                                    } catch (java.io.UnsupportedEncodingException exception) {
                                        throw new IllegalStateException(exception);
                                    }
                                    if (unknownLength) {
                                        org.mockito.Mockito.doReturn(-1).when(tracked).getContentLength();
                                        org.mockito.Mockito.doReturn(-1L).when(tracked).getContentLengthLong();
                                    }
                                    return tracked;
                                }))
                        .andExpect(status().isUnauthorized())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

                assertEquals("{\"message\":\"Unauthorized: No token provided\"}", response);
                assertEquals(0, bodyAccesses.get(), target[0] + " " + target[1]);
            }
        }
        verify(profileService, never()).updateProfile(any(), any());
        verify(messageService, never()).sendTextMessage(any(), any(), any());
    }

    @Test
    void oversizedAuthenticatedProtectedRequestReturns413WithoutLeakingBody() throws Exception {
        authenticate(user());
        String oversized = "{\"profilePic\":\"" + "secret-image-bytes".repeat(200000) + "\"}";
        String response = mockMvc.perform(put("/api/auth/update-profile")
                        .cookie(new MockCookie("jwt", "valid-token"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(oversized))
                .andExpect(status().isPayloadTooLarge())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertFalse(response.contains("secret-image-bytes"));
        assertEquals("{\"message\":\"Request body is too large\"}", response);
        verify(profileService, never()).updateProfile(any(), any());
    }

    @Test
    void requestBodyLimitRunsOnceAfterCorsAndAuthorization() {
        List<jakarta.servlet.Filter> filters = securityFilterChain.getFilters();
        List<jakarta.servlet.Filter> matching = filters.stream()
                .filter(filter -> filter instanceof RequestBodySizeLimitFilter)
                .toList();
        assertEquals(1, matching.size());
        int index = filters.indexOf(matching.get(0));
        int cors = -1;
        int jwt = -1;
        int authorization = -1;
        for (int i = 0; i < filters.size(); i++) {
            if (filters.get(i) instanceof org.springframework.web.filter.CorsFilter) cors = i;
            if (filters.get(i) instanceof JwtAuthenticationFilter) jwt = i;
            if (filters.get(i) instanceof org.springframework.security.web.access.intercept.AuthorizationFilter) {
                authorization = i;
            }
        }
        assertTrue(cors >= 0 && cors < index);
        assertTrue(jwt >= 0 && jwt < index);
        assertTrue(authorization >= 0 && authorization < index);
    }

    @Test
    void validSizeUnauthenticatedProfileUpdateStillReturns401() throws Exception {
        mockMvc.perform(put("/api/auth/update-profile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"profilePic\":\"data:image/png;base64,AAAA\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void invalidJsonWithinTheLimitStillReturns400() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid request body"));
    }

    private void authenticate(User user) {
        when(jwtService.verify("valid-token")).thenReturn(user.getId());
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
    }

    private User user() {
        User user = new User();
        user.setId(42);
        user.setFullName("Taylor Person");
        user.setEmail("person@example.com");
        user.setPassword("hash");
        user.setProfilePic("");
        return user;
    }
}
