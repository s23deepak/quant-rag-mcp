package com.example.finqa.analysis;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/assistant/chat")
public class AssistantChatController {

    private final AssistantChatRouterService routerService;

    public AssistantChatController(AssistantChatRouterService routerService) {
        this.routerService = routerService;
    }

    @PostMapping
    public AssistantChatResponse chat(@RequestBody AssistantChatRequest request) {
        return routerService.chat(request.sessionId(), request.prompt());
    }
}
