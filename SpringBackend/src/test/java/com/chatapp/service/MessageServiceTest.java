package com.chatapp.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chatapp.dto.MessageResponse;
import com.chatapp.dto.SendMessageRequest;
import com.chatapp.entity.Message;
import com.chatapp.entity.User;
import com.chatapp.exception.ApiException;
import com.chatapp.repository.MessageRepository;
import com.chatapp.repository.UserRepository;
import com.chatapp.realtime.NewMessageEvent;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.mockito.Mockito.inOrder;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class MessageServiceTest {

    @Mock
    private MessageRepository messageRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private EntityManager entityManager;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private ImageUploadService imageUploadService;

    private MessageService messageService;

    @BeforeEach
    void setUp() {
        messageService =
                new MessageService(
                        messageRepository, userRepository, entityManager, eventPublisher, imageUploadService, "UTC");
    }

    @Test
    void createsTextMessageUsingAuthenticatedUserAsSender() {
        User sender = user(1);
        User receiver = user(2);
        when(entityManager.getReference(User.class, 1)).thenReturn(sender);
        when(userRepository.findById(2)).thenReturn(Optional.of(receiver));
        when(messageRepository.saveAndFlush(any(Message.class))).thenAnswer(invocation -> {
            Message message = invocation.getArgument(0);
            message.setId(15);
            return message;
        });

        MessageResponse response =
                messageService.sendTextMessage(sender, "2", new SendMessageRequest("Hello", null));

        verify(messageRepository).saveAndFlush(org.mockito.ArgumentMatchers.argThat(message ->
                message.getSender() == sender
                        && message.getReceiver() == receiver
                        && "Hello".equals(message.getText())
                        && message.getImage() == null));
        verify(entityManager).refresh(any(Message.class));
        assertEquals(15, response.id());
        assertEquals(1, response.senderId());
        assertEquals(2, response.receiverId());
        assertEquals("Hello", response.text());
        assertNull(response.image());
        verify(eventPublisher).publishEvent(new NewMessageEvent(2, response));
        verify(imageUploadService, never()).uploadImage(any());
    }

    @Test
    void createsImageOnlyMessageAndPublishesAfterPersistence() {
        User sender = user(1);
        User receiver = user(2);
        String imageData = "data:image/png;base64,AAAA";
        String imageUrl = "https://res.cloudinary.com/example/image/upload/chat.png";
        when(entityManager.getReference(User.class, 1)).thenReturn(sender);
        when(userRepository.findById(2)).thenReturn(Optional.of(receiver));
        when(imageUploadService.uploadImage(imageData)).thenReturn(imageUrl);
        when(messageRepository.saveAndFlush(any(Message.class))).thenAnswer(invocation -> {
            Message message = invocation.getArgument(0);
            message.setId(16);
            return message;
        });

        MessageResponse response =
                messageService.sendTextMessage(sender, "2", new SendMessageRequest(null, imageData));

        assertEquals(16, response.id());
        assertNull(response.text());
        assertEquals(imageUrl, response.image());
        InOrder order = inOrder(imageUploadService, messageRepository, entityManager, eventPublisher);
        order.verify(imageUploadService).uploadImage(imageData);
        order.verify(messageRepository).saveAndFlush(org.mockito.ArgumentMatchers.argThat(message ->
                message.getSender() == sender
                        && message.getReceiver() == receiver
                        && message.getText() == null
                        && imageUrl.equals(message.getImage())));
        order.verify(entityManager).refresh(any(Message.class));
        order.verify(eventPublisher).publishEvent(new NewMessageEvent(2, response));
    }

    @Test
    void createsTextAndImageMessage() {
        User sender = user(1);
        User receiver = user(2);
        when(entityManager.getReference(User.class, 1)).thenReturn(sender);
        when(userRepository.findById(2)).thenReturn(Optional.of(receiver));
        when(imageUploadService.uploadImage("data:image/png;base64,AAAA"))
                .thenReturn("https://res.cloudinary.com/example/image/upload/chat.png");
        when(messageRepository.saveAndFlush(any(Message.class))).thenAnswer(invocation -> invocation.getArgument(0));

        MessageResponse response = messageService.sendTextMessage(
                sender, "2", new SendMessageRequest("Caption", "data:image/png;base64,AAAA"));

        assertEquals("Caption", response.text());
        assertEquals("https://res.cloudinary.com/example/image/upload/chat.png", response.image());
    }

    @Test
    void doesNotPersistOrNotifyWhenImageUploadFails() {
        User sender = user(1);
        when(userRepository.findById(2)).thenReturn(Optional.of(user(2)));
        when(imageUploadService.uploadImage("data:image/png;base64,AAAA"))
                .thenThrow(new ApiException(HttpStatus.BAD_GATEWAY, "Image upload failed."));

        ApiException exception = assertThrows(
                ApiException.class,
                () -> messageService.sendTextMessage(
                        sender, "2", new SendMessageRequest(null, "data:image/png;base64,AAAA")));

        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatus());
        assertEquals("Image upload failed.", exception.getMessage());
        verify(messageRepository, never()).saveAndFlush(any(Message.class));
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void retrievesLatestConversationMessagesInAscendingChronologicalOrder() {
        User currentUser = user(1);
        Message outgoing = message(11, currentUser, user(2), "outgoing");
        Message incoming = message(12, user(2), currentUser, "incoming");
        when(messageRepository.findConversationMessages(1, 2, PageRequest.of(0, 100)))
                .thenReturn(List.of(incoming, outgoing));

        List<MessageResponse> response = messageService.getConversationMessages(currentUser, "2");

        assertEquals(List.of("outgoing", "incoming"), response.stream().map(MessageResponse::text).toList());
        assertEquals(List.of(1, 2), response.stream().map(MessageResponse::senderId).toList());
        verify(messageRepository).findConversationMessages(1, 2, PageRequest.of(0, 100));
    }

    @Test
    void returnsEmptyConversationWithoutExposingMessagesForOtherUsers() {
        User currentUser = user(1);
        when(messageRepository.findConversationMessages(1, 3, PageRequest.of(0, 100)))
                .thenReturn(List.of());

        assertEquals(List.of(), messageService.getConversationMessages(currentUser, "3"));

        verify(messageRepository).findConversationMessages(1, 3, PageRequest.of(0, 100));
        verify(messageRepository, never()).findConversationMessages(2, 3, PageRequest.of(0, 100));
    }

    @Test
    void rejectsMalformedReceiverId() {
        ApiException exception = assertThrows(
                ApiException.class,
                () -> messageService.getConversationMessages(user(1), "not-an-id"));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Invalid receiver id.", exception.getMessage());
    }

    @Test
    void rejectsUnknownReceiverWithoutPersisting() {
        when(userRepository.findById(999)).thenReturn(Optional.empty());

        ApiException exception = assertThrows(
                ApiException.class,
                () -> messageService.sendTextMessage(user(1), "999", new SendMessageRequest("Hello", null)));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatus());
        assertEquals("Receiver not found.", exception.getMessage());
        verify(messageRepository, never()).saveAndFlush(any(Message.class));
    }

    @Test
    void rejectsSelfMessagingBeforeReceiverLookup() {
        ApiException exception = assertThrows(
                ApiException.class,
                () -> messageService.sendTextMessage(user(1), "1", new SendMessageRequest("Hello", null)));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Cannot send message to yourself.", exception.getMessage());
        verify(userRepository, never()).findById(1);
        verify(messageRepository, never()).saveAndFlush(any(Message.class));
    }

    @Test
    void rejectsMessageWithoutTextOrImage() {
        ApiException emptyMessage = assertThrows(
                ApiException.class,
                () -> messageService.sendTextMessage(user(1), "2", new SendMessageRequest("", null)));
        assertEquals("Text or image is required.", emptyMessage.getMessage());
        verify(userRepository, never()).findById(2);
    }

    private User user(Integer id) {
        User user = new User();
        user.setId(id);
        user.setFullName("User " + id);
        user.setEmail(id + "@example.test");
        return user;
    }

    private Message message(Integer id, User sender, User receiver, String text) {
        Message message = new Message(sender, receiver, text);
        message.setId(id);
        return message;
    }
}
