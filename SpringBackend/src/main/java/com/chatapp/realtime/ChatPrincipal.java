package com.chatapp.realtime;

import java.security.Principal;

public record ChatPrincipal(Integer userId) implements Principal {

    public ChatPrincipal {
        if (userId == null || userId < 1) {
            throw new IllegalArgumentException("userId must be positive");
        }
    }

    @Override
    public String getName() {
        return userId.toString();
    }
}
