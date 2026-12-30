package com.chatapp.realtime;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.context.event.EventListener;

@Component
public class UserPresenceService {

    private static final String PRESENCE_TOPIC = "/topic/presence";

    private final SimpMessagingTemplate messagingTemplate;
    private final Map<Integer, Set<String>> sessionsByUser = new HashMap<>();
    private final Map<String, Integer> userBySession = new HashMap<>();

    public UserPresenceService(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    @EventListener
    public void onSessionConnected(SessionConnectedEvent event) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
        if (event.getUser() instanceof ChatPrincipal principal) {
            connect(principal, accessor.getSessionId());
        }
    }

    @EventListener
    public void onSessionDisconnected(SessionDisconnectEvent event) {
        disconnect(event.getSessionId());
    }

    synchronized void connect(ChatPrincipal principal, String sessionId) {
        if (principal == null || sessionId == null || userBySession.containsKey(sessionId)) {
            return;
        }

        Integer userId = principal.userId();
        userBySession.put(sessionId, userId);
        sessionsByUser.computeIfAbsent(userId, ignored -> new HashSet<>()).add(sessionId);
        publishPresence();
    }

    synchronized void disconnect(String sessionId) {
        Integer userId = userBySession.remove(sessionId);
        if (userId == null) {
            return;
        }

        Set<String> sessions = sessionsByUser.get(userId);
        sessions.remove(sessionId);
        if (sessions.isEmpty()) {
            sessionsByUser.remove(userId);
        }
        publishPresence();
    }

    synchronized List<String> onlineUserIds() {
        List<Integer> sortedIds = new ArrayList<>(sessionsByUser.keySet());
        sortedIds.sort(Integer::compareTo);
        return sortedIds.stream().map(String::valueOf).toList();
    }

    private void publishPresence() {
        messagingTemplate.convertAndSend(PRESENCE_TOPIC, onlineUserIds());
    }
}
