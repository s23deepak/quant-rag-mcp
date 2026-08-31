package com.example.finqa.analysis;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private final PromptAnalysisService promptAnalysisService;

    public ChatController(PromptAnalysisService promptAnalysisService) {
        this.promptAnalysisService = promptAnalysisService;
    }

    @PostMapping
    public AnalysisResponse analyze(@RequestBody AnalysisRequest request) {
        return promptAnalysisService.analyze(request.prompt());
    }
}
