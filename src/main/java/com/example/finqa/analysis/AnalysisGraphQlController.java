package com.example.finqa.analysis;

import com.example.finqa.external.FinancialStatementResult;
import com.example.finqa.tools.FinancialStatementTool;

import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

@Controller
public class AnalysisGraphQlController {

    private final PromptAnalysisService promptAnalysisService;
    private final ResearchCopilotService researchCopilotService;
    private final AgentOrchestratorService agentOrchestratorService;
    private final FinancialStatementTool financialStatementTool;

    public AnalysisGraphQlController(PromptAnalysisService promptAnalysisService,
                                     ResearchCopilotService researchCopilotService,
                                     AgentOrchestratorService agentOrchestratorService,
                                     FinancialStatementTool financialStatementTool) {
        this.promptAnalysisService = promptAnalysisService;
        this.researchCopilotService = researchCopilotService;
        this.agentOrchestratorService = agentOrchestratorService;
        this.financialStatementTool = financialStatementTool;
    }

    @QueryMapping
    public AnalysisResponse analyzePrompt(@Argument String prompt) {
        return promptAnalysisService.analyze(prompt);
    }

    @QueryMapping
    public ResearchResponse researchCopilot(@Argument String prompt) {
        return researchCopilotService.research(prompt);
    }

    @QueryMapping
    public AgentGraphQlResponse agentChat(@Argument String sessionId, @Argument String message) {
        return AgentGraphQlResponse.from(agentOrchestratorService.chat(sessionId, message));
    }

    @QueryMapping
    public FinancialStatementResult financialStatements(
            @Argument String symbol,
            @Argument String company,
            @Argument Integer startYear,
            @Argument Integer endYear) {
        return financialStatementTool.getFinancialStatements(
                symbol, company, startYear, endYear, "income_statement", "annual");
    }
}
