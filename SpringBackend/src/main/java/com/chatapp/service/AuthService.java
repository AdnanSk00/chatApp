package com.chatapp.service;

import com.chatapp.dto.LoginRequest;
import com.chatapp.dto.SignupRequest;
import com.chatapp.entity.User;
import com.chatapp.exception.ApiException;
import com.chatapp.repository.UserRepository;
import com.chatapp.security.JwtService;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final Pattern EMAIL_STRUCTURE_PATTERN = Pattern.compile("^[^@]+@[^@]+\\.[^@]+$");
    private static final String INVALID_CREDENTIALS_MESSAGE = "Invalid credentials";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional
    public AuthResult signup(SignupRequest request) {
        String fullName = request.fullName();
        String email = request.email();
        String password = request.password() == null ? "" : request.password();
        if (isEmpty(fullName) || isEmpty(email) || password.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "All fields are required");
        }
        if (password.length() < 6) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Password must be at least 6 characters");
        }
        if (!isValidEmail(email)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Please enter a valid email address");
        }
        if (userRepository.findByEmail(email).isPresent()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Email already exists");
        }

        User user = new User();
        user.setFullName(fullName);
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode(trimLikeNode(password)));
        user.setProfilePic("");

        User savedUser = userRepository.saveAndFlush(user);
        return new AuthResult(savedUser, jwtService.issueToken(savedUser.getId()));
    }

    @Transactional(readOnly = true)
    public AuthResult login(LoginRequest request) {
        String email = request.email();
        String password = request.password() == null ? "" : request.password();
        if (isEmpty(email) || password.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Email and password are required");
        }

        Optional<User> user = userRepository.findByEmail(email);
        if (user.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, INVALID_CREDENTIALS_MESSAGE);
        }
        if (!passwordEncoder.matches(trimLikeNode(password), user.get().getPassword())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, INVALID_CREDENTIALS_MESSAGE);
        }
        return new AuthResult(user.get(), jwtService.issueToken(user.get().getId()));
    }

    private String trimLikeNode(String value) {
        // Match ECMAScript String.trim, including NBSP and BOM.
        int start = 0;
        int end = value.length();
        while (start < end) {
            int codePoint = value.codePointAt(start);
            if (!isNodeWhitespace(codePoint)) {
                break;
            }
            start += Character.charCount(codePoint);
        }
        while (end > start) {
            int codePoint = value.codePointBefore(end);
            if (!isNodeWhitespace(codePoint)) {
                break;
            }
            end -= Character.charCount(codePoint);
        }
        return value.substring(start, end);
    }

    private boolean isValidEmail(String email) {
        return EMAIL_STRUCTURE_PATTERN.matcher(email).matches()
                && email.codePoints().noneMatch(this::isNodeWhitespace);
    }

    private boolean isNodeWhitespace(int codePoint) {
        return (codePoint >= 0x0009 && codePoint <= 0x000D)
                || codePoint == 0x0020
                || codePoint == 0x00A0
                || codePoint == 0x1680
                || (codePoint >= 0x2000 && codePoint <= 0x200A)
                || codePoint == 0x2028
                || codePoint == 0x2029
                || codePoint == 0x202F
                || codePoint == 0x205F
                || codePoint == 0x3000
                || codePoint == 0xFEFF;
    }

    private boolean isEmpty(String value) {
        return value == null || value.isEmpty();
    }
}
