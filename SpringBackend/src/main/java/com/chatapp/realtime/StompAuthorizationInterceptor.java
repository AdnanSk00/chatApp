package com.chatapp.realtime;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

@Component
public class StompAuthorizationInterceptor implements ChannelInterceptor {

    private static final String PRESENCE_TOPIC = "/topic/presence";
    private static final String PRESENCE_SNAPSHOT = "/app/presence";
    private static final String NEW_MESSAGE_QUEUE = "/user/queue/newMessage";
    private static final String ARCHIVED_UPDATED_QUEUE = "/user/queue/archivedUpdated";

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(message);
        StompCommand command = accessor.getCommand();
        if (command == null) {
            throw new AccessDeniedException("Unsupported STOMP frame");
        }

        switch (command) {
            case CONNECT, STOMP -> requireAuthenticatedUser(accessor);
            case SUBSCRIBE -> {
                requireAuthenticatedUser(accessor);
                if (!isAllowedSubscription(accessor.getDestination())) {
                    throw new AccessDeniedException("Subscription is not allowed");
                }
            }
            case UNSUBSCRIBE, DISCONNECT -> requireAuthenticatedUser(accessor);
            default -> throw new AccessDeniedException("STOMP command is not allowed");
        }
        return message;
    }

    private void requireAuthenticatedUser(StompHeaderAccessor accessor) {
        if (!(accessor.getUser() instanceof ChatPrincipal principal)
                || principal.userId() == null
                || principal.userId() < 1) {
            throw new AccessDeniedException("Authentication is required");
        }
    }

    private boolean isAllowedSubscription(String destination) {
        return PRESENCE_TOPIC.equals(destination)
                || PRESENCE_SNAPSHOT.equals(destination)
                || NEW_MESSAGE_QUEUE.equals(destination)
                || ARCHIVED_UPDATED_QUEUE.equals(destination);
    }
}
