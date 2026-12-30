package com.chatapp.realtime;

import com.chatapp.entity.User;
import java.security.Principal;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;

@Component
public class JwtHandshakeHandler extends DefaultHandshakeHandler {

    @Override
    protected Principal determineUser(
            ServerHttpRequest request,
            WebSocketHandler wsHandler,
            Map<String, Object> attributes) {
        User user = authenticatedUser(request.getPrincipal());
        if (user == null) {
            user = authenticatedUser(SecurityContextHolder.getContext().getAuthentication());
        }
        return user == null || user.getId() == null ? null : new ChatPrincipal(user.getId());
    }

    private User authenticatedUser(Principal principal) {
        if (principal instanceof Authentication authentication
                && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof User user) {
            return user;
        }
        if (principal instanceof User user) {
            return user;
        }
        return null;
    }
}
