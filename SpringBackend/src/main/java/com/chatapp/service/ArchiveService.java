package com.chatapp.service;

import com.chatapp.entity.User;
import com.chatapp.exception.ApiException;
import com.chatapp.repository.UserRepository;
import com.chatapp.realtime.ArchivedChatsUpdatedEvent;
import com.chatapp.dto.ArchivedChatsResponse;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ArchiveService {

    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;

    public ArchiveService(UserRepository userRepository, ApplicationEventPublisher eventPublisher) {
        this.userRepository = userRepository;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public List<Integer> archive(User authenticatedUser, String partnerIdValue) {
        Integer partnerId = parsePartnerId(partnerIdValue);
        Integer authenticatedUserId = authenticatedUserId(authenticatedUser);

        if (authenticatedUserId.equals(partnerId)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Cannot archive yourself");
        }

        User user = findAuthenticatedUserForUpdate(authenticatedUserId);
        if (!userRepository.existsById(partnerId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Partner not found");
        }

        List<Integer> archivedChats = normalize(user.getArchivedChats());
        if (!archivedChats.contains(partnerId)) {
            archivedChats.add(partnerId);
        }
        persistIfChanged(user, archivedChats);
        publishUpdate(authenticatedUserId, archivedChats);
        return List.copyOf(archivedChats);
    }

    @Transactional
    public List<Integer> unarchive(User authenticatedUser, String partnerIdValue) {
        Integer partnerId = parsePartnerId(partnerIdValue);
        User user = findAuthenticatedUserForUpdate(authenticatedUserId(authenticatedUser));

        List<Integer> archivedChats = normalize(user.getArchivedChats());
        archivedChats.removeIf(id -> id.equals(partnerId));
        persistIfChanged(user, archivedChats);
        publishUpdate(authenticatedUserId(authenticatedUser), archivedChats);
        return List.copyOf(archivedChats);
    }

    @Transactional(readOnly = true)
    public List<Integer> getArchivedChats(User authenticatedUser) {
        Integer authenticatedUserId = authenticatedUserId(authenticatedUser);
        User user = userRepository.findById(authenticatedUserId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Unauthorized: User not found"));
        return List.copyOf(normalize(user.getArchivedChats()));
    }

    private Integer authenticatedUserId(User authenticatedUser) {
        if (authenticatedUser == null || authenticatedUser.getId() == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Unauthorized: User not found");
        }
        return authenticatedUser.getId();
    }

    private User findAuthenticatedUserForUpdate(Integer authenticatedUserId) {
        return userRepository.findByIdForUpdate(authenticatedUserId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Unauthorized: User not found"));
    }

    private Integer parsePartnerId(String partnerIdValue) {
        if (partnerIdValue == null || !partnerIdValue.matches("[0-9]+")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid partner id");
        }
        try {
            int partnerId = Integer.parseInt(partnerIdValue);
            if (partnerId <= 0) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid partner id");
            }
            return partnerId;
        } catch (NumberFormatException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid partner id");
        }
    }

    private List<Integer> normalize(List<Integer> archivedChats) {
        if (archivedChats == null || archivedChats.isEmpty()) {
            return new ArrayList<>();
        }
        Set<Integer> uniqueIds = new LinkedHashSet<>();
        for (Integer id : archivedChats) {
            if (id != null && id > 0) {
                uniqueIds.add(id);
            }
        }
        return new ArrayList<>(uniqueIds);
    }

    private void persistIfChanged(User user, List<Integer> archivedChats) {
        if (!Objects.equals(user.getArchivedChats(), archivedChats)) {
            user.setArchivedChats(new ArrayList<>(archivedChats));
            userRepository.save(user);
        }
    }

    private void publishUpdate(Integer userId, List<Integer> archivedChats) {
        eventPublisher.publishEvent(new ArchivedChatsUpdatedEvent(
                userId,
                new ArchivedChatsResponse(List.copyOf(archivedChats))));
    }
}
