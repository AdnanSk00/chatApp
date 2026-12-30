package com.chatapp.controller;

import com.chatapp.dto.ArchivedChatsResponse;
import com.chatapp.entity.User;
import com.chatapp.service.ArchiveService;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users")
public class ArchiveController {

    private final ArchiveService archiveService;

    public ArchiveController(ArchiveService archiveService) {
        this.archiveService = archiveService;
    }

    @PostMapping("/{id}/archive")
    public ArchivedChatsResponse archive(
            @PathVariable String id,
            @AuthenticationPrincipal User authenticatedUser) {
        return response(archiveService.archive(authenticatedUser, id));
    }

    @PostMapping("/{id}/unarchive")
    public ArchivedChatsResponse unarchive(
            @PathVariable String id,
            @AuthenticationPrincipal User authenticatedUser) {
        return response(archiveService.unarchive(authenticatedUser, id));
    }

    @GetMapping("/archived/me")
    public ArchivedChatsResponse getMyArchivedChats(@AuthenticationPrincipal User authenticatedUser) {
        return response(archiveService.getArchivedChats(authenticatedUser));
    }

    private ArchivedChatsResponse response(List<Integer> archivedChats) {
        return new ArchivedChatsResponse(archivedChats);
    }
}
