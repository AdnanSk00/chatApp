package com.chatapp.realtime;

import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class RealtimeNotificationListener {

    private final SimpMessagingTemplate messagingTemplate;

    public RealtimeNotificationListener(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onNewMessage(NewMessageEvent event) {
        messagingTemplate.convertAndSendToUser(
                event.recipientId().toString(),
                "/queue/newMessage",
                event.message());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onArchivedChatsUpdated(ArchivedChatsUpdatedEvent event) {
        messagingTemplate.convertAndSendToUser(
                event.userId().toString(),
                "/queue/archivedUpdated",
                event.response());
    }
}
