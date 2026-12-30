package com.chatapp.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chatapp.dto.LoginRequest;
import com.chatapp.dto.SignupRequest;
import com.chatapp.entity.User;
import com.chatapp.exception.ApiException;
import com.chatapp.repository.UserRepository;
import com.chatapp.security.JwtService;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final String NODE_BCRYPT_HASH =
            "$2a$10$rZzqFSV1wpjUbTwVG6U0wuvLxbq.9kMuC9ST3Q0vB6KvQR3Gi/Dqi";

    @Mock
    private UserRepository userRepository;

    @Mock
    private JwtService jwtService;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(10);
    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(userRepository, passwordEncoder, jwtService);
    }

    @Test
    void signupHashesTrimmedPasswordAndReturnsNewUser() {
        when(userRepository.findByEmail("person@example.com")).thenReturn(Optional.empty());
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            saved.setId(42);
            return saved;
        });
        when(jwtService.issueToken(42)).thenReturn("signed-token");

        AuthResult result = authService.signup(
                new SignupRequest("Taylor Person", "person@example.com", "  secret  "));

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(userCaptor.capture());
        String storedPassword = userCaptor.getValue().getPassword();
        assertNotEquals("  secret  ", storedPassword);
        assertTrue(storedPassword.startsWith("$2a$10$"));
        assertTrue(passwordEncoder.matches("secret", storedPassword));
        assertFalse(passwordEncoder.matches("  secret  ", storedPassword));
        assertEquals(42, result.user().getId());
        assertEquals("signed-token", result.token());
        assertEquals("", result.user().getProfilePic());
    }

    @Test
    void signupAndLoginMatchNodeUnicodePasswordTrimming() {
        when(userRepository.findByEmail("person@example.com")).thenReturn(Optional.empty());
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            saved.setId(42);
            return saved;
        });
        when(jwtService.issueToken(42)).thenReturn("signed-token");

        AuthResult result = authService.signup(
                new SignupRequest("Taylor Person", "person@example.com", "\u00a0secret\u00a0"));

        assertTrue(passwordEncoder.matches("secret", result.user().getPassword()));

        when(userRepository.findByEmail("person@example.com")).thenReturn(Optional.of(result.user()));
        AuthResult loginResult = authService.login(
                new LoginRequest("person@example.com", "\ufeffsecret\ufeff"));

        assertEquals(42, loginResult.user().getId());
    }

    @Test
    void verifiesBcryptJsPasswordHashes() {
        assertTrue(passwordEncoder.matches("bcrypt-interop-fixture", NODE_BCRYPT_HASH));
    }

    @Test
    void signupRejectsDuplicateEmailWithoutWriting() {
        User existing = new User();
        existing.setEmail("person@example.com");
        when(userRepository.findByEmail("person@example.com")).thenReturn(Optional.of(existing));

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.signup(
                        new SignupRequest("Taylor Person", "person@example.com", "secret1")));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Email already exists", exception.getMessage());
        verify(userRepository, never()).saveAndFlush(any(User.class));
    }

    @Test
    void loginAcceptsMatchingBcryptPassword() {
        User existing = user("secret");
        when(userRepository.findByEmail("person@example.com")).thenReturn(Optional.of(existing));
        when(jwtService.issueToken(42)).thenReturn("signed-token");

        AuthResult result = authService.login(new LoginRequest("person@example.com", " secret "));

        assertEquals(42, result.user().getId());
        assertEquals("signed-token", result.token());
    }

    @Test
    void loginRejectsIncorrectPassword() {
        when(userRepository.findByEmail("person@example.com"))
                .thenReturn(Optional.of(user("correct-secret")));

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.login(new LoginRequest("person@example.com", "wrong-secret")));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Invalid credentials", exception.getMessage());
    }

    @Test
    void loginRejectsUnknownEmail() {
        when(userRepository.findByEmail("missing@example.com")).thenReturn(Optional.empty());

        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.login(new LoginRequest("missing@example.com", "secret1")));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Invalid credentials", exception.getMessage());
    }

    @Test
    void signupPreservesExistingValidationMessages() {
        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.signup(new SignupRequest("", "not-an-email", "short")));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("All fields are required", exception.getMessage());
    }

    @Test
    void signupRejectsUnicodeWhitespaceInEmailLikeNode() {
        ApiException exception = assertThrows(
                ApiException.class,
                () -> authService.signup(
                        new SignupRequest("Taylor Person", "person\u00a0@example.com", "secret1")));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Please enter a valid email address", exception.getMessage());
    }

    private User user(String rawPassword) {
        User user = new User();
        user.setId(42);
        user.setFullName("Taylor Person");
        user.setEmail("person@example.com");
        user.setPassword(passwordEncoder.encode(rawPassword));
        user.setProfilePic("");
        return user;
    }
}
