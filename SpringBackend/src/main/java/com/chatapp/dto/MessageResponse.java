package com.chatapp.dto;

import com.chatapp.entity.Message;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

public record MessageResponse(
        Integer id,
        Integer senderId,
        Integer receiverId,
        String text,
        String image,
        String createdAt,
        String updatedAt) {

    private static final DateTimeFormatter NODE_TIMESTAMP_FORMAT =
            DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT)
                    .withZone(ZoneOffset.UTC);

    public static MessageResponse from(Message message, ZoneId applicationTimeZone) {
        return new MessageResponse(
                message.getId(),
                message.getSender().getId(),
                message.getReceiver().getId(),
                message.getText(),
                message.getImage(),
                toNodeTimestamp(message.getCreatedAt(), applicationTimeZone),
                toNodeTimestamp(message.getUpdatedAt(), applicationTimeZone));
    }

    private static String toNodeTimestamp(LocalDateTime timestamp, ZoneId applicationTimeZone) {
        if (timestamp == null) {
            return null;
        }
        Instant instant = timestamp.atZone(applicationTimeZone).toInstant().truncatedTo(ChronoUnit.MILLIS);
        return NODE_TIMESTAMP_FORMAT.format(instant);
    }
}
