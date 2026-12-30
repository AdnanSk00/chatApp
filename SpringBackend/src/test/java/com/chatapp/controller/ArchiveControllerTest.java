package com.chatapp.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chatapp.config.SecurityConfig;
import com.chatapp.entity.User;
import com.chatapp.exception.AuthExceptionHandler;
import com.chatapp.repository.UserRepository;
import com.chatapp.security.JwtAuthenticationFilter;
import com.chatapp.security.JwtService;
import com.chatapp.service.ArchiveService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockCookie;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ArchiveController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class, AuthExceptionHandler.class})
@TestPropertySource(properties = {
        "app.jwt.secret=test-key-with-at-least-thirty-two-bytes",
        "app.client-url=http://localhost:5173",
        "app.node-env=development"
})
class ArchiveControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ArchiveService archiveService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @Test
    void archiveEndpointRequiresAuthentication() throws Exception {
        mockMvc.perform(post("/api/users/2/archive"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unarchiveEndpointRequiresAuthentication() throws Exception {
        mockMvc.perform(post("/api/users/2/unarchive"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void archiveUsesJwtPrincipalAndReturnsNodeCompatibleBody() throws Exception {
        User authenticatedUser = user(7);
        when(jwtService.verify("valid-token")).thenReturn(7);
        when(userRepository.findById(7)).thenReturn(Optional.of(authenticatedUser));
        when(archiveService.archive(authenticatedUser, "2")).thenReturn(List.of(2));

        mockMvc.perform(post("/api/users/2/archive")
                        .cookie(new MockCookie("jwt", "valid-token"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":99}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archivedChats[0]").value(2));

        verify(archiveService).archive(authenticatedUser, "2");
    }

    @Test
    void unarchiveReturnsArchivedChatsArray() throws Exception {
        User authenticatedUser = user(7);
        when(jwtService.verify("valid-token")).thenReturn(7);
        when(userRepository.findById(7)).thenReturn(Optional.of(authenticatedUser));
        when(archiveService.unarchive(authenticatedUser, "2")).thenReturn(List.of());

        mockMvc.perform(post("/api/users/2/unarchive")
                        .cookie(new MockCookie("jwt", "valid-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archivedChats").isArray())
                .andExpect(jsonPath("$.archivedChats").isEmpty());

        verify(archiveService).unarchive(authenticatedUser, "2");
    }

    @Test
    void getMyArchivedChatsRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/users/archived/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void getMyArchivedChatsReturnsNodeCompatibleBody() throws Exception {
        User authenticatedUser = user(7);
        when(jwtService.verify("valid-token")).thenReturn(7);
        when(userRepository.findById(7)).thenReturn(Optional.of(authenticatedUser));
        when(archiveService.getArchivedChats(authenticatedUser)).thenReturn(List.of(2, 3));

        mockMvc.perform(get("/api/users/archived/me")
                        .cookie(new MockCookie("jwt", "valid-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archivedChats[0]").value(2))
                .andExpect(jsonPath("$.archivedChats[1]").value(3));

        verify(archiveService).getArchivedChats(authenticatedUser);
    }

    private User user(Integer id) {
        User user = new User();
        user.setId(id);
        user.setFullName("Authenticated User");
        user.setEmail("user@example.com");
        user.setPassword("never-return-this-hash");
        user.setArchivedChats(List.of());
        return user;
    }
}
