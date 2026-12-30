package com.chatapp.realtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.chatapp.entity.User;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.socket.WebSocketHandler;

class JwtHandshakeHandlerTest {

    private final TestableHandshakeHandler handler = new TestableHandshakeHandler();

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void mapsTheExistingAuthenticatedUserToTheWebSocketPrincipal() {
        User user = user(17);
        Principal authentication =
                UsernamePasswordAuthenticationToken.authenticated(user, null, List.of());
        ServerHttpRequest request = mock(ServerHttpRequest.class);
        when(request.getPrincipal()).thenReturn(authentication);

        assertEquals(new ChatPrincipal(17), handler.determine(request));
    }

    @Test
    void rejectsAHandshakeWithoutAnAuthenticatedUser() {
        ServerHttpRequest request = mock(ServerHttpRequest.class);
        when(request.getPrincipal()).thenReturn(null);

        assertNull(handler.determine(request));
    }

    private User user(Integer id) {
        User user = new User();
        user.setId(id);
        return user;
    }

    private static class TestableHandshakeHandler extends JwtHandshakeHandler {
        Principal determine(ServerHttpRequest request) {
            return super.determineUser(request, mock(WebSocketHandler.class), Map.of());
        }
    }
}
