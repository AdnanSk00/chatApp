package com.chatapp.realtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;

class PresenceControllerTest {

    @Test
    void returnsCurrentOnlineUsersForTheAuthenticatedPresenceSubscription() {
        UserPresenceService presenceService = mock(UserPresenceService.class);
        when(presenceService.onlineUserIds()).thenReturn(List.of("3", "17"));

        assertEquals(List.of("3", "17"), new PresenceController(presenceService).getOnlineUsers());
    }
}
