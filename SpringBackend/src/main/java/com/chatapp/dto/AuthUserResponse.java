package com.chatapp.dto;

import com.chatapp.entity.User;

public record AuthUserResponse(Integer id, String fullName, String email, String profilePic) {

    public static AuthUserResponse from(User user) {
        return new AuthUserResponse(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getProfilePic() == null ? "" : user.getProfilePic());
    }
}
