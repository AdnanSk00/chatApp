package com.chatapp.realtime;

import com.chatapp.dto.MessageResponse;

public record NewMessageEvent(Integer recipientId, MessageResponse message) {
}
