package com.chatapp.service;

import com.chatapp.dto.AuthUserResponse;
import com.chatapp.entity.User;
import com.chatapp.exception.ApiException;
import com.chatapp.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProfileService {

    private final UserRepository userRepository;
    private final ImageUploadService imageUploadService;

    public ProfileService(UserRepository userRepository, ImageUploadService imageUploadService) {
        this.userRepository = userRepository;
        this.imageUploadService = imageUploadService;
    }

    @Transactional
    public AuthUserResponse updateProfile(User authenticatedUser, String profilePic) {
        if (profilePic == null || profilePic.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Profile picture URL is required");
        }

        User user = userRepository.findById(authenticatedUser.getId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found."));
        user.setProfilePic(imageUploadService.uploadProfileImage(profilePic));
        return AuthUserResponse.from(userRepository.saveAndFlush(user));
    }
}
