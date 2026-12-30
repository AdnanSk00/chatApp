package com.chatapp.realtime;

import com.chatapp.dto.ArchivedChatsResponse;

public record ArchivedChatsUpdatedEvent(Integer userId, ArchivedChatsResponse response) {
}
