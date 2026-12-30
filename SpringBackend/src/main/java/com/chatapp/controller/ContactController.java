package com.chatapp.controller;

import com.chatapp.dto.ContactResponse;
import com.chatapp.entity.User;
import com.chatapp.service.ContactService;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/messages")
public class ContactController {

    private final ContactService contactService;

    public ContactController(ContactService contactService) {
        this.contactService = contactService;
    }

    @GetMapping("/contacts")
    public List<ContactResponse> getContacts(@AuthenticationPrincipal User user) {
        return contactService.getContacts(user);
    }

    @GetMapping("/chats")
    public List<ContactResponse> getChatPartners(@AuthenticationPrincipal User user) {
        return contactService.getChatPartners(user);
    }
}
