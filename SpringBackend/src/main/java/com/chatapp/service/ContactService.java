package com.chatapp.service;

import com.chatapp.dto.ContactResponse;
import com.chatapp.entity.User;
import com.chatapp.repository.MessageRepository;
import com.chatapp.repository.UserRepository;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ContactService {

    private final UserRepository userRepository;
    private final MessageRepository messageRepository;

    public ContactService(UserRepository userRepository, MessageRepository messageRepository) {
        this.userRepository = userRepository;
        this.messageRepository = messageRepository;
    }

    public List<ContactResponse> getContacts(User authenticatedUser) {
        Set<Integer> archivedIds = archivedIds(authenticatedUser);
        return userRepository.findContactsExcludingUser(authenticatedUser.getId()).stream()
                .map(user -> ContactResponse.from(user, archivedIds.contains(user.getId())))
                .toList();
    }

    public List<ContactResponse> getChatPartners(User authenticatedUser) {
        List<Integer> partnerIds = messageRepository
                .findChatPartnerIdsByUserIdOrderByLatestMessageDesc(authenticatedUser.getId());
        if (partnerIds.isEmpty()) {
            return List.of();
        }

        Set<Integer> archivedIds = archivedIds(authenticatedUser);
        List<Integer> uniquePartnerIds = new LinkedHashSet<>(partnerIds).stream()
                .filter(Objects::nonNull)
                .filter(id -> !id.equals(authenticatedUser.getId()))
                .toList();
        if (uniquePartnerIds.isEmpty()) {
            return List.of();
        }

        Map<Integer, User> usersById = userRepository.findAllById(uniquePartnerIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        return uniquePartnerIds.stream()
                .map(usersById::get)
                .filter(Objects::nonNull)
                .map(user -> ContactResponse.from(user, archivedIds.contains(user.getId())))
                .toList();
    }

    private Set<Integer> archivedIds(User user) {
        return user.getArchivedChats() == null
                ? Set.of()
                : new HashSet<>(user.getArchivedChats());
    }
}
