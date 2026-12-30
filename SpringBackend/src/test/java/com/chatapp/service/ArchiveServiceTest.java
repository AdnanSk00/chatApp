package com.chatapp.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chatapp.entity.User;
import com.chatapp.exception.ApiException;
import com.chatapp.repository.UserRepository;
import com.chatapp.dto.ArchivedChatsResponse;
import com.chatapp.realtime.ArchivedChatsUpdatedEvent;
import java.util.List;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class ArchiveServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private ArchiveService archiveService;

    @BeforeEach
    void setUp() {
        archiveService = new ArchiveService(userRepository, eventPublisher);
    }

    @Test
    void archiveAppendsPartnerToAuthenticatedUsersList() {
        User authenticatedUser = user(1, List.of(4));
        when(userRepository.findByIdForUpdate(1)).thenReturn(Optional.of(authenticatedUser));
        when(userRepository.existsById(2)).thenReturn(true);

        assertEquals(List.of(4, 2), archiveService.archive(authenticatedUser, "2"));
        assertEquals(List.of(4, 2), authenticatedUser.getArchivedChats());
        verify(userRepository).save(authenticatedUser);
        verify(eventPublisher).publishEvent(
                new ArchivedChatsUpdatedEvent(1, new ArchivedChatsResponse(List.of(4, 2))));
    }

    @Test
    void archiveDoesNotDuplicatePartner() {
        User authenticatedUser = user(1, List.of(2, 4));
        when(userRepository.findByIdForUpdate(1)).thenReturn(Optional.of(authenticatedUser));
        when(userRepository.existsById(2)).thenReturn(true);

        assertEquals(List.of(2, 4), archiveService.archive(authenticatedUser, "2"));
        verify(userRepository, never()).save(authenticatedUser);
    }

    @Test
    void archiveTreatsNullListAsEmpty() {
        User authenticatedUser = user(1, null);
        when(userRepository.findByIdForUpdate(1)).thenReturn(Optional.of(authenticatedUser));
        when(userRepository.existsById(2)).thenReturn(true);

        assertEquals(List.of(2), archiveService.archive(authenticatedUser, "2"));
        assertEquals(List.of(2), authenticatedUser.getArchivedChats());
    }

    @Test
    void archiveAppendsPartnerToEmptyList() {
        User authenticatedUser = user(1, List.of());
        when(userRepository.findByIdForUpdate(1)).thenReturn(Optional.of(authenticatedUser));
        when(userRepository.existsById(2)).thenReturn(true);

        assertEquals(List.of(2), archiveService.archive(authenticatedUser, "2"));
    }

    @Test
    void archiveRejectsInvalidPartnerId() {
        ApiException exception = assertThrows(
                ApiException.class,
                () -> archiveService.archive(user(1, List.of()), "not-an-id"));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        verifyNoInteractions(userRepository);
    }

    @Test
    void archiveRejectsNonexistentPartner() {
        User authenticatedUser = user(1, List.of());
        when(userRepository.findByIdForUpdate(1)).thenReturn(Optional.of(authenticatedUser));
        when(userRepository.existsById(9)).thenReturn(false);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> archiveService.archive(authenticatedUser, "9"));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatus());
        verify(userRepository, never()).save(authenticatedUser);
    }

    @Test
    void archiveRejectsSelf() {
        ApiException exception = assertThrows(
                ApiException.class,
                () -> archiveService.archive(user(1, List.of()), "1"));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        verifyNoInteractions(userRepository);
    }

    @Test
    void unarchiveRemovesPartnerAndDuplicateEntries() {
        User authenticatedUser = user(1, List.of(2, 3, 2));
        when(userRepository.findByIdForUpdate(1)).thenReturn(Optional.of(authenticatedUser));

        assertEquals(List.of(3), archiveService.unarchive(authenticatedUser, "2"));
        assertEquals(List.of(3), authenticatedUser.getArchivedChats());
        verify(userRepository).save(authenticatedUser);
    }

    @Test
    void unarchiveNullListReturnsAndPersistsEmptyList() {
        User authenticatedUser = user(1, null);
        when(userRepository.findByIdForUpdate(1)).thenReturn(Optional.of(authenticatedUser));

        assertEquals(List.of(), archiveService.unarchive(authenticatedUser, "2"));
        assertEquals(List.of(), authenticatedUser.getArchivedChats());
        verify(userRepository).save(authenticatedUser);
    }

    @Test
    void unarchiveOfNonexistentPartnerRemainsIdempotent() {
        User authenticatedUser = user(1, List.of(3));
        when(userRepository.findByIdForUpdate(1)).thenReturn(Optional.of(authenticatedUser));

        assertEquals(List.of(3), archiveService.unarchive(authenticatedUser, "9"));
        verify(userRepository, never()).save(authenticatedUser);
    }

    @Test
    void archivedListsAreScopedToAuthenticatedUser() {
        User authenticatedUser = user(1, List.of(3));
        User otherUser = user(2, List.of(4));
        when(userRepository.findByIdForUpdate(1)).thenReturn(Optional.of(authenticatedUser));
        when(userRepository.existsById(5)).thenReturn(true);

        assertEquals(List.of(3, 5), archiveService.archive(authenticatedUser, "5"));

        assertEquals(List.of(4), otherUser.getArchivedChats());
        verify(userRepository).save(authenticatedUser);
        verify(userRepository, never()).findByIdForUpdate(2);
        verify(userRepository, never()).save(otherUser);
    }

    @Test
    void getArchivedChatsTreatsNullAsEmpty() {
        User authenticatedUser = user(1, null);
        when(userRepository.findById(1)).thenReturn(Optional.of(authenticatedUser));

        assertEquals(List.of(), archiveService.getArchivedChats(authenticatedUser));
    }

    private User user(Integer id, List<Integer> archivedChats) {
        User user = new User();
        user.setId(id);
        user.setArchivedChats(archivedChats);
        return user;
    }
}
