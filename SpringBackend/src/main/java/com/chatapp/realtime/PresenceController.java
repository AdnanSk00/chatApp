package com.chatapp.realtime;

import java.util.List;
import org.springframework.messaging.simp.annotation.SubscribeMapping;
import org.springframework.stereotype.Controller;

@Controller
public class PresenceController {

    private final UserPresenceService presenceService;

    public PresenceController(UserPresenceService presenceService) {
        this.presenceService = presenceService;
    }

    @SubscribeMapping("/presence")
    public List<String> getOnlineUsers() {
        return presenceService.onlineUserIds();
    }
}
