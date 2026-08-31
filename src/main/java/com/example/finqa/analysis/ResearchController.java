package com.example.finqa.analysis;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/research")
public class ResearchController {

    private final ResearchCopilotService researchCopilotService;

    public ResearchController(ResearchCopilotService researchCopilotService) {
        this.researchCopilotService = researchCopilotService;
    }

    @PostMapping
    public ResearchResponse research(@RequestBody ResearchRequest request) {
        return researchCopilotService.research(request.prompt());
    }
}
