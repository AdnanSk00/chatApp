package com.chatapp.controller;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chatapp.config.SecurityConfig;
import com.chatapp.dto.MessageResponse;
import com.chatapp.dto.SendMessageRequest;
import com.chatapp.entity.User;
import com.chatapp.exception.ApiException;
import com.chatapp.exception.AuthExceptionHandler;
import com.chatapp.exception.MessageExceptionHandler;
import com.chatapp.repository.UserRepository;
import com.chatapp.security.JwtAuthenticationFilter;
import com.chatapp.security.JwtService;
import com.chatapp.service.MessageService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockCookie;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(MessageController.class)
@Import({
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        AuthExceptionHandler.class,
        MessageExceptionHandler.class
})
@TestPropertySource(properties = {
        "app.jwt.secret=test-key-with-at-least-thirty-two-bytes",
        "app.client-url=http://localhost:5173",
        "app.node-env=development"
})
class MessageControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MessageService messageService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @Test
    void messageEndpointsRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/messages/2"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/messages/send/2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"Hello\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/ws"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void retrievalReturnsMessageFieldsWithoutUserObjects() throws Exception {
        User authenticatedUser = user(1);
        when(jwtService.verify("valid-token")).thenReturn(1);
        when(userRepository.findById(1)).thenReturn(Optional.of(authenticatedUser));
        when(messageService.getConversationMessages(authenticatedUser, "2"))
                .thenReturn(List.of(new MessageResponse(
                        15, 1, 2, "Hello", null,
                        "2026-12-29T04:30:00.000Z",
                        "2026-12-29T04:30:00.000Z")));

        mockMvc.perform(get("/api/messages/2").cookie(new MockCookie("jwt", "valid-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(15))
                .andExpect(jsonPath("$[0].senderId").value(1))
                .andExpect(jsonPath("$[0].receiverId").value(2))
                .andExpect(jsonPath("$[0].text").value("Hello"))
                .andExpect(jsonPath("$[0].image").value(nullValue()))
                .andExpect(jsonPath("$[0].createdAt").value("2026-12-29T04:30:00.000Z"))
                .andExpect(jsonPath("$[0].updatedAt").value("2026-12-29T04:30:00.000Z"))
                .andExpect(jsonPath("$[0].sender").doesNotExist())
                .andExpect(jsonPath("$[0].email").doesNotExist())
                .andExpect(jsonPath("$[0].password").doesNotExist());
    }

    @Test
    void sendIgnoresForgedSenderIdAndUsesAuthenticatedUser() throws Exception {
        User authenticatedUser = user(1);
        when(jwtService.verify("valid-token")).thenReturn(1);
        when(userRepository.findById(1)).thenReturn(Optional.of(authenticatedUser));
        when(messageService.sendTextMessage(
                        authenticatedUser, "2", new SendMessageRequest("Hello", null)))
                .thenReturn(new MessageResponse(15, 1, 2, "Hello", null, null, null));

        mockMvc.perform(post("/api/messages/send/2")
                        .cookie(new MockCookie("jwt", "valid-token"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"Hello\",\"senderId\":999}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.senderId").value(1))
                .andExpect(jsonPath("$.receiverId").value(2))
                .andExpect(jsonPath("$.email").doesNotExist());

        verify(messageService).sendTextMessage(
                authenticatedUser, "2", new SendMessageRequest("Hello", null));
    }

    @Test
    void databaseConstraintFailureUsesMessagingErrorEnvelope() throws Exception {
        User authenticatedUser = user(1);
        when(jwtService.verify("valid-token")).thenReturn(1);
        when(userRepository.findById(1)).thenReturn(Optional.of(authenticatedUser));
        when(messageService.sendTextMessage(
                        authenticatedUser, "2", new SendMessageRequest("Hello", null)))
                .thenThrow(new DataIntegrityViolationException("dummy"));

        mockMvc.perform(post("/api/messages/send/2")
                        .cookie(new MockCookie("jwt", "valid-token"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"Hello\"}"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("Internal server error"))
                .andExpect(jsonPath("$.message").doesNotExist());
    }

    @Test
    void validationFailureKeepsNodeMessageErrorEnvelope() throws Exception {
        User authenticatedUser = user(1);
        when(jwtService.verify("valid-token")).thenReturn(1);
        when(userRepository.findById(1)).thenReturn(Optional.of(authenticatedUser));
        when(messageService.sendTextMessage(
                        authenticatedUser, "1", new SendMessageRequest("Hello", null)))
                .thenThrow(new ApiException(HttpStatus.BAD_REQUEST, "Cannot send message to yourself."));

        mockMvc.perform(post("/api/messages/send/1")
                        .cookie(new MockCookie("jwt", "valid-token"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"Hello\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Cannot send message to yourself."))
                .andExpect(jsonPath("$.error").doesNotExist());
    }

    private User user(Integer id) {
        User user = new User();
        user.setId(id);
        user.setFullName("Authenticated User");
        user.setEmail("user@example.test");
        user.setPassword("never-return-this-hash");
        return user;
    }
}
