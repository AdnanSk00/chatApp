package com.chatapp.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.chatapp.entity.Message;
import com.chatapp.entity.User;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class MessageResponseTest {

    @Test
    void serializesLocalTimestampAsUtcWithNodeMillisecondPrecision() {
        Message message = message(LocalDateTime.parse("2026-12-29T10:00:00.123987"));

        MessageResponse response = MessageResponse.from(message, ZoneId.of("Europe/Paris"));

        assertEquals("2026-12-29T09:00:00.123Z", response.createdAt());
        assertEquals("2026-12-29T09:00:00.123Z", response.updatedAt());
    }

    @Test
    void utcApplicationZoneKeepsUtcWallTimeAndAlwaysEmitsMilliseconds() {
        Message message = message(LocalDateTime.parse("2026-12-29T10:00:00"));

        MessageResponse response = MessageResponse.from(message, ZoneId.of("UTC"));

        assertEquals("2026-12-29T10:00:00.000Z", response.createdAt());
        assertEquals("2026-12-29T10:00:00.000Z", response.updatedAt());
    }

    @Test
    void nullTimestampsRemainNull() {
        MessageResponse response = MessageResponse.from(message(null), ZoneId.of("UTC"));

        assertNull(response.createdAt());
        assertNull(response.updatedAt());
    }

    private Message message(LocalDateTime timestamp) {
        User sender = user(1);
        User receiver = user(2);
        Message message = new Message(sender, receiver, "Test");
        message.setId(3);
        message.setCreatedAt(timestamp);
        message.setUpdatedAt(timestamp);
        return message;
    }

    private User user(Integer id) {
        User user = new User();
        user.setId(id);
        return user;
    }
}
