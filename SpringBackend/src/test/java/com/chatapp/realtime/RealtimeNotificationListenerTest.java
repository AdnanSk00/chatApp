package com.chatapp.realtime;

import static org.mockito.Mockito.verify;

import com.chatapp.dto.ArchivedChatsResponse;
import com.chatapp.dto.MessageResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;

class RealtimeNotificationListenerTest {

    private SimpMessagingTemplate messagingTemplate;
    private RealtimeNotificationListener listener;

    @BeforeEach
    void setUp() {
        messagingTemplate = org.mockito.Mockito.mock(SimpMessagingTemplate.class);
        listener = new RealtimeNotificationListener(messagingTemplate);
    }

    @Test
    void sendsNewMessageOnlyToThePersistedReceiversPrivateQueue() {
        MessageResponse message =
                new MessageResponse(11, 3, 17, "hello", null, "2026-01-01T00:00:00.000Z", null);

        listener.onNewMessage(new NewMessageEvent(17, message));

        verify(messagingTemplate).convertAndSendToUser("17", "/queue/newMessage", message);
    }

    @Test
    void sendsArchiveSnapshotOnlyToTheOwningUsersPrivateQueue() {
        ArchivedChatsResponse response = new ArchivedChatsResponse(java.util.List.of(3, 9));

        listener.onArchivedChatsUpdated(new ArchivedChatsUpdatedEvent(17, response));

        verify(messagingTemplate).convertAndSendToUser("17", "/queue/archivedUpdated", response);
    }
}
