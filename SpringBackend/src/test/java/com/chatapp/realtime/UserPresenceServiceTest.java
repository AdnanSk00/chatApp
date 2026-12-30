package com.chatapp.realtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.messaging.simp.SimpMessagingTemplate;

class UserPresenceServiceTest {

    private SimpMessagingTemplate messagingTemplate;
    private UserPresenceService presenceService;

    @BeforeEach
    void setUp() {
        messagingTemplate = org.mockito.Mockito.mock(SimpMessagingTemplate.class);
        presenceService = new UserPresenceService(messagingTemplate);
    }

    @Test
    void tracksMultipleSessionsAndOnlyMarksUserOfflineAfterTheLastDisconnect() {
        ChatPrincipal user = new ChatPrincipal(17);

        presenceService.connect(user, "session-a");
        presenceService.connect(user, "session-a");
        presenceService.connect(user, "session-b");
        assertEquals(List.of("17"), presenceService.onlineUserIds());

        presenceService.disconnect("session-a");
        assertEquals(List.of("17"), presenceService.onlineUserIds());
        presenceService.disconnect("session-a");
        presenceService.disconnect("session-b");
        assertEquals(List.of(), presenceService.onlineUserIds());

        presenceService.connect(user, "session-c");
        assertEquals(List.of("17"), presenceService.onlineUserIds());

        ArgumentCaptor<Object> snapshots = ArgumentCaptor.forClass(Object.class);
        verify(messagingTemplate, times(5))
                .convertAndSend(eq("/topic/presence"), snapshots.capture());
        assertEquals(
                List.of(List.of("17"), List.of("17"), List.of("17"), List.of(), List.of("17")),
                snapshots.getAllValues());
        verifyNoMoreInteractions(messagingTemplate);
    }

    @Test
    void returnsPresenceIdsAsSortedStringsLikeTheSocketIoContract() {
        presenceService.connect(new ChatPrincipal(17), "session-17");
        presenceService.connect(new ChatPrincipal(3), "session-3");

        assertEquals(List.of("3", "17"), presenceService.onlineUserIds());
    }
}
