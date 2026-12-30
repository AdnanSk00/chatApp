package com.chatapp.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chatapp.dto.AuthUserResponse;
import com.chatapp.entity.User;
import com.chatapp.exception.ApiException;
import com.chatapp.repository.UserRepository;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class ProfileServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private ImageUploadService imageUploadService;

    private ProfileService profileService;

    @BeforeEach
    void setUp() {
        profileService = new ProfileService(userRepository, imageUploadService);
    }

    @Test
    void uploadsAndUpdatesOnlyTheAuthenticatedUsersProfilePicture() {
        User authenticatedUser = user(42, "old-profile-url");
        when(userRepository.findById(42)).thenReturn(Optional.of(authenticatedUser));
        when(imageUploadService.uploadProfileImage("data:image/png;base64,AAAA"))
                .thenReturn("https://res.cloudinary.com/demo/image/upload/profile.png");
        when(userRepository.saveAndFlush(authenticatedUser)).thenReturn(authenticatedUser);

        AuthUserResponse response = profileService.updateProfile(authenticatedUser, "data:image/png;base64,AAAA");

        assertEquals(42, response.id());
        assertEquals("person@example.test", response.email());
        assertEquals("https://res.cloudinary.com/demo/image/upload/profile.png", response.profilePic());
        assertEquals("Person", response.fullName());
        assertEquals(response.profilePic(), authenticatedUser.getProfilePic());
        verify(userRepository).findById(42);
        verify(userRepository).saveAndFlush(authenticatedUser);
    }

    @Test
    void rejectsBlankProfilePictureBeforeUpload() {
        ApiException exception = assertThrows(
                ApiException.class,
                () -> profileService.updateProfile(user(42, ""), " "));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        verify(imageUploadService, never()).uploadProfileImage(" ");
        verify(userRepository, never()).saveAndFlush(org.mockito.ArgumentMatchers.any(User.class));
    }

    @Test
    void doesNotUploadIfAuthenticatedUserNoLongerExists() {
        when(userRepository.findById(42)).thenReturn(Optional.empty());

        ApiException exception = assertThrows(
                ApiException.class,
                () -> profileService.updateProfile(user(42, ""), "data:image/png;base64,AAAA"));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatus());
        verify(imageUploadService, never()).uploadProfileImage(org.mockito.ArgumentMatchers.anyString());
    }

    private User user(Integer id, String profilePic) {
        User user = new User();
        user.setId(id);
        user.setFullName("Person");
        user.setEmail("person@example.test");
        user.setPassword("never-return-this-hash");
        user.setProfilePic(profilePic);
        return user;
    }
}
