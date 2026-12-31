package com.claimguard.web;

import com.claimguard.service.InboxService;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class InboxController {
    private final InboxService inbox;

    public InboxController(InboxService inbox) {
        this.inbox = inbox;
    }

    @GetMapping("/notices")
    public List<InboxService.Notice> notices(Principal user) {
        return inbox.list(user.getName(), null);
    }

    @PostMapping("/notices/{id}/read")
    public Map<String, Boolean> read(@PathVariable long id, Principal user) {
        inbox.markRead(user.getName(), id);
        return Map.of("read", true);
    }

    @GetMapping("/admin/coverage")
    public List<InboxService.Gap> gaps() {
        return inbox.gaps();
    }
}

