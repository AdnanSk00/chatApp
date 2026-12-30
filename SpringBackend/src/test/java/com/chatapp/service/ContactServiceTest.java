package com.chatapp.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chatapp.dto.ContactResponse;
import com.chatapp.entity.User;
import com.chatapp.repository.MessageRepository;
import com.chatapp.repository.UserRepository;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ContactServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private MessageRepository messageRepository;

    private ContactService contactService;

    @BeforeEach
    void setUp() {
        contactService = new ContactService(userRepository, messageRepository);
    }

    @Test
    void getContactsUsesRepositoryOrderAndExcludesCurrentUser() {
        User currentUser = user(1, "Current User", List.of(3));
        User contact = user(2, "A Contact", List.of());
        when(userRepository.findContactsExcludingUser(1)).thenReturn(List.of(contact));

        List<ContactResponse> contacts = contactService.getContacts(currentUser);

        assertEquals(1, contacts.size());
        assertEquals(2, contacts.get(0).id());
        assertFalse(contacts.get(0).isArchived());
        assertEquals(List.of(), contacts.get(0).archivedChats());
        assertFalse(contacts.get(0).toString().contains("password"));
        verify(userRepository).findContactsExcludingUser(1);
    }

    @Test
    void getChatPartnersDeduplicatesIncomingAndOutgoingPartnersAndPreservesLatestFirstOrder() {
        User currentUser = user(1, "Current User", List.of(3));
        User incomingPartner = user(2, "Incoming Partner", List.of());
        User outgoingPartner = user(3, "Outgoing Partner", List.of());
        // The repository orders by latest message across both directions; partner 3 repeats
        // because the conversation contains messages sent and received by the current user.
        when(messageRepository.findChatPartnerIdsByUserIdOrderByLatestMessageDesc(1))
                .thenReturn(List.of(3, 2, 1, 3));
        when(userRepository.findAllById(List.of(3, 2)))
                .thenReturn(List.of(incomingPartner, outgoingPartner));

        List<ContactResponse> partners = contactService.getChatPartners(currentUser);

        assertEquals(List.of(3, 2), partners.stream().map(ContactResponse::id).toList());
        assertTrue(partners.get(0).isArchived());
        assertFalse(partners.get(1).isArchived());
    }

    @Test
    void getChatPartnersReturnsEmptyWhenThereAreNoMessages() {
        when(messageRepository.findChatPartnerIdsByUserIdOrderByLatestMessageDesc(1))
                .thenReturn(List.of());

        assertTrue(contactService.getChatPartners(user(1, "Current User", List.of())).isEmpty());
    }

    private User user(Integer id, String fullName, List<Integer> archivedChats) {
        User user = new User();
        user.setId(id);
        user.setFullName(fullName);
        user.setEmail(id + "@example.com");
        user.setPassword("must-not-appear-in-contact-response");
        user.setProfilePic("");
        user.setArchivedChats(archivedChats);
        return user;
    }
}
