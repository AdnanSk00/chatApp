package com.chatapp.dto;

import com.chatapp.entity.User;
import java.time.LocalDateTime;
import java.util.List;

public record CurrentUserResponse(
        Integer id,
        String fullName,
        String email,
        String profilePic,
        List<Integer> archivedChats,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public static CurrentUserResponse from(User user) {
        List<Integer> archivedChats =
                user.getArchivedChats() == null ? List.of() : List.copyOf(user.getArchivedChats());
        return new CurrentUserResponse(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getProfilePic() == null ? "" : user.getProfilePic(),
                archivedChats,
                user.getCreatedAt(),
                user.getUpdatedAt());
    }
}
