package com.chatapp.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chatapp.config.SecurityConfig;
import com.chatapp.dto.ContactResponse;
import com.chatapp.entity.User;
import com.chatapp.exception.AuthExceptionHandler;
import com.chatapp.repository.UserRepository;
import com.chatapp.security.JwtAuthenticationFilter;
import com.chatapp.security.JwtService;
import com.chatapp.service.ContactService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockCookie;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ContactController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class, AuthExceptionHandler.class})
@TestPropertySource(properties = {
        "app.jwt.secret=test-key-with-at-least-thirty-two-bytes",
        "app.client-url=http://localhost:5173",
        "app.node-env=development"
})
class ContactControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ContactService contactService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @Test
    void contactsEndpointRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/messages/contacts"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void contactsEndpointReturnsSafeContactData() throws Exception {
        User authenticatedUser = user(1);
        when(jwtService.verify("valid-token")).thenReturn(1);
        when(userRepository.findById(1)).thenReturn(Optional.of(authenticatedUser));
        when(contactService.getContacts(authenticatedUser)).thenReturn(List.of(
                new ContactResponse(2, "Contact Name", "contact@example.com", "", List.of(),
                        null, null, false)));

        mockMvc.perform(get("/api/messages/contacts").cookie(new MockCookie("jwt", "valid-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(2))
                .andExpect(jsonPath("$[0].fullName").value("Contact Name"))
                .andExpect(jsonPath("$[0].isArchived").value(false))
                .andExpect(jsonPath("$[0].password").doesNotExist());

        verify(contactService).getContacts(authenticatedUser);
    }

    @Test
    void chatsEndpointReturnsPartnerArray() throws Exception {
        User authenticatedUser = user(1);
        when(jwtService.verify("valid-token")).thenReturn(1);
        when(userRepository.findById(1)).thenReturn(Optional.of(authenticatedUser));
        when(contactService.getChatPartners(authenticatedUser)).thenReturn(List.of());

        mockMvc.perform(get("/api/messages/chats").cookie(new MockCookie("jwt", "valid-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$").isEmpty());

        verify(contactService).getChatPartners(authenticatedUser);
    }

    private User user(Integer id) {
        User user = new User();
        user.setId(id);
        user.setFullName("Authenticated User");
        user.setEmail("user@example.com");
        user.setPassword("never-return-this-hash");
        user.setProfilePic("");
        user.setArchivedChats(List.of());
        return user;
    }
}
