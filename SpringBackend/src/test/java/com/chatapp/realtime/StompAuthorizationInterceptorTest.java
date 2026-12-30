package com.chatapp.realtime;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;

class StompAuthorizationInterceptorTest {

    private StompAuthorizationInterceptor interceptor;
    private MessageChannel channel;

    @BeforeEach
    void setUp() {
        interceptor = new StompAuthorizationInterceptor();
        channel = mock(MessageChannel.class);
    }

    @Test
    void acceptsConnectWithTheJwtAuthenticatedPrincipal() {
        Message<?> connect = message(StompCommand.CONNECT, new ChatPrincipal(17), null);

        assertSame(connect, interceptor.preSend(connect, channel));
    }

    @Test
    void rejectsUnauthenticatedConnectionsAndSubscriptions() {
        Message<?> connect = message(StompCommand.CONNECT, null, null);
        Message<?> subscribe = message(StompCommand.SUBSCRIBE, null, "/topic/presence");

        assertThrows(AccessDeniedException.class, () -> interceptor.preSend(connect, channel));
        assertThrows(AccessDeniedException.class, () -> interceptor.preSend(subscribe, channel));
    }

    @Test
    void allowsOnlyTheDefinedPresenceAndPrivateUserSubscriptions() {
        for (String destination : new String[] {
                "/app/presence",
                "/topic/presence",
                "/user/queue/newMessage",
                "/user/queue/archivedUpdated"
        }) {
            Message<?> subscribe =
                    message(StompCommand.SUBSCRIBE, new ChatPrincipal(17), destination);
            assertSame(subscribe, interceptor.preSend(subscribe, channel));
        }

        for (String destination : new String[] {
                "/user/18/queue/newMessage",
                "/queue/newMessage",
                "/topic/private",
                "/app/private"
        }) {
            Message<?> subscribe =
                    message(StompCommand.SUBSCRIBE, new ChatPrincipal(17), destination);
            assertThrows(AccessDeniedException.class, () -> interceptor.preSend(subscribe, channel));
        }
    }

    @Test
    void blocksClientPublishedStompMessages() {
        Message<?> send = message(StompCommand.SEND, new ChatPrincipal(17), "/app/messages");

        assertThrows(AccessDeniedException.class, () -> interceptor.preSend(send, channel));
    }

    private Message<?> message(StompCommand command, ChatPrincipal principal, String destination) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        accessor.setSessionId("test-session");
        accessor.setUser(principal);
        if (destination != null) {
            accessor.setDestination(destination);
        }
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }
}
