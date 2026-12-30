package com.chatapp.service;

import com.chatapp.dto.MessageResponse;
import com.chatapp.dto.SendMessageRequest;
import com.chatapp.entity.Message;
import com.chatapp.entity.User;
import com.chatapp.exception.ApiException;
import com.chatapp.repository.MessageRepository;
import com.chatapp.repository.UserRepository;
import com.chatapp.realtime.NewMessageEvent;
import jakarta.persistence.EntityManager;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class MessageService {

    private static final int DEFAULT_MESSAGE_LIMIT = 100;

    private final MessageRepository messageRepository;
    private final UserRepository userRepository;
    private final EntityManager entityManager;
    private final ApplicationEventPublisher eventPublisher;
    private final ImageUploadService imageUploadService;
    private final ZoneId applicationTimeZone;

    public MessageService(
            MessageRepository messageRepository,
            UserRepository userRepository,
            EntityManager entityManager,
            ApplicationEventPublisher eventPublisher,
            ImageUploadService imageUploadService,
            @Value("${app.time-zone}") String applicationTimeZone) {
        this.messageRepository = messageRepository;
        this.userRepository = userRepository;
        this.entityManager = entityManager;
        this.eventPublisher = eventPublisher;
        this.imageUploadService = imageUploadService;
        this.applicationTimeZone = ZoneId.of(applicationTimeZone);
    }

    public List<MessageResponse> getConversationMessages(User authenticatedUser, String receiverId) {
        Integer parsedReceiverId = parseReceiverId(receiverId);
        List<Message> latestMessages = new ArrayList<>(
                messageRepository.findConversationMessages(
                        authenticatedUser.getId(),
                        parsedReceiverId,
                        PageRequest.of(0, DEFAULT_MESSAGE_LIMIT)));
        Collections.reverse(latestMessages);
        return latestMessages.stream()
                .map(message -> MessageResponse.from(message, applicationTimeZone))
                .toList();
    }

    @Transactional
    public MessageResponse sendTextMessage(
            User authenticatedUser, String receiverId, SendMessageRequest request) {
        Integer parsedReceiverId = parseReceiverId(receiverId);
        if (request == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Text or image is required.");
        }
        boolean hasText = request.text() != null && !request.text().isEmpty();
        boolean hasImage = request.image() != null && !request.image().isEmpty();

        if (!hasText && !hasImage) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Text or image is required.");
        }
        if (authenticatedUser.getId().equals(parsedReceiverId)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Cannot send message to yourself.");
        }

        Optional<User> receiver = userRepository.findById(parsedReceiverId);
        if (receiver.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Receiver not found.");
        }
        String imageUrl = hasImage ? imageUploadService.uploadImage(request.image()) : null;

        Message message = new Message(
                entityManager.getReference(User.class, authenticatedUser.getId()),
                receiver.get(),
                request.text());
        message.setImage(imageUrl);

        Message savedMessage = messageRepository.saveAndFlush(message);
        entityManager.refresh(savedMessage);
        MessageResponse response = MessageResponse.from(savedMessage, applicationTimeZone);
        eventPublisher.publishEvent(new NewMessageEvent(response.receiverId(), response));
        return response;
    }

    private Integer parseReceiverId(String receiverId) {
        try {
            int parsedId = Integer.parseInt(receiverId);
            if (parsedId <= 0) {
                throw new NumberFormatException("Receiver id must be positive");
            }
            return parsedId;
        } catch (NumberFormatException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid receiver id.");
        }
    }
}
