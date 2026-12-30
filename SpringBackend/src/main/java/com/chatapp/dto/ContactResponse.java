package com.chatapp.dto;

import com.chatapp.entity.User;
import java.time.LocalDateTime;
import java.util.List;

public record ContactResponse(
        Integer id,
        String fullName,
        String email,
        String profilePic,
        List<Integer> archivedChats,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        boolean isArchived) {

    public static ContactResponse from(User user, boolean isArchived) {
        return new ContactResponse(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getProfilePic() == null ? "" : user.getProfilePic(),
                List.of(),
                user.getCreatedAt(),
                user.getUpdatedAt(),
                isArchived);
    }
}
