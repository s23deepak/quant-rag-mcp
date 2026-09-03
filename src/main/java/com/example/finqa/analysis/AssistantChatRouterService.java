package com.example.finqa.analysis;

import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.example.finqa.external.CompanySymbolMatch;
import com.example.finqa.synthetic.SyntheticFilingRepository;
import com.example.finqa.tools.CompanySymbolTool;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class AssistantChatRouterService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AssistantChatRouterService.class);

    private final PromptAnalysisService promptAnalysisService;
    private final ResearchCopilotService researchCopilotService;
    private final AgentOrchestratorService agentOrchestratorService;
    private final SyntheticFilingRepository syntheticFilingRepository;
    private final AssistantIntentClassifier intentClassifier;
    private final CompanySymbolTool companySymbolTool;

    @Autowired
    public AssistantChatRouterService(
            PromptAnalysisService promptAnalysisService,
            ResearchCopilotService researchCopilotService,
            AgentOrchestratorService agentOrchestratorService,
            SyntheticFilingRepository syntheticFilingRepository,
            AssistantIntentClassifier intentClassifier,
            CompanySymbolTool companySymbolTool) {
        this.promptAnalysisService = promptAnalysisService;
        this.researchCopilotService = researchCopilotService;
        this.agentOrchestratorService = agentOrchestratorService;
        this.syntheticFilingRepository = syntheticFilingRepository;
        this.intentClassifier = intentClassifier;
        this.companySymbolTool = companySymbolTool;
    }

    public AssistantChatResponse chat(String sessionId, String prompt) {
        String normalizedPrompt = prompt == null ? "" : prompt.trim();
        AssistantChatResponse llmRoutedResponse = routeWithClassifier(sessionId, normalizedPrompt);
        if (llmRoutedResponse != null) {
            return llmRoutedResponse;
        }
        if (shouldUseAgent(normalizedPrompt)) {
            return AssistantChatResponse.agent(agentOrchestratorService.chat(sessionId, normalizedPrompt))
                    .withRoute("deterministic", "Matched fallback agent routing rules.");
        }
        if (shouldUseResearch(normalizedPrompt)) {
            return AssistantChatResponse.research(researchCopilotService.research(normalizedPrompt))
                    .withRoute("deterministic", "Matched fallback research routing rules.");
        }
        return AssistantChatResponse.calculation(promptAnalysisService.analyze(normalizedPrompt))
                .withRoute("deterministic", "Defaulted to calculation workflow.");
    }

    private AssistantChatResponse routeWithClassifier(String sessionId, String prompt) {
        AssistantRouteDecision decision;
        try {
            decision = intentClassifier.classify(prompt);
        } catch (RuntimeException ex) {
            return null;
        }
        if (decision == null || !decision.routable()) {
            return null;
        }
        LOGGER.info("Assistant request routed by LLM classifier to workflow={} reason={}",
                decision.normalizedWorkflow(),
                decision.reason());
        if ("calculation".equals(decision.normalizedWorkflow()) && shouldUseResearch(prompt)) {
            return AssistantChatResponse.research(researchCopilotService.research(prompt))
                    .withRoute("deterministic", "Corrected LLM route: analysis/trend prompt requires research workflow.");
        }
        AssistantRouteToolContext toolContext = executeRouteToolCalls(decision);
        AssistantChatResponse response = switch (decision.normalizedWorkflow()) {
            case "agent" -> AssistantChatResponse.agent(agentOrchestratorService.chat(
                    sessionId,
                    prompt,
                    toolContext.toolCalls(),
                    toolContext.symbolMatches()));
            case "research" -> AssistantChatResponse.research(researchCopilotService.research(prompt));
            case "calculation" -> AssistantChatResponse.calculation(promptAnalysisService.analyze(prompt));
            default -> null;
        };
        return response == null ? null : response.withRoute("llm", decision.reason());
    }

    private AssistantRouteToolContext executeRouteToolCalls(AssistantRouteDecision decision) {
        if (decision.toolCalls().isEmpty()) {
            return new AssistantRouteToolContext(List.of(), Map.of());
        }
        List<AgentToolCall> toolCalls = new ArrayList<>();
        Map<String, CompanySymbolMatch> symbolMatches = new LinkedHashMap<>();
        for (AssistantToolCallRequest request : decision.toolCalls()) {
            if (!"search-company-symbols".equals(request.tool())) {
                continue;
            }
            String query = stringArgument(request.arguments(), "query");
            if (query.isBlank()) {
                continue;
            }
            long started = System.nanoTime();
            CompanySymbolMatch match = companySymbolTool.searchCompanySymbols(query);
            long durationMs = (System.nanoTime() - started) / 1_000_000;
            toolCalls.add(new AgentToolCall(
                    "search-company-symbols",
                    Map.of("query", query),
                    symbolMatchOutput(match),
                    match.resolved() ? "complete" : "warning",
                    durationMs));
            symbolMatches.put(normalizeSymbolQuery(query), match);
        }
        return new AssistantRouteToolContext(toolCalls, symbolMatches);
    }

    private String stringArgument(Map<String, Object> arguments, String key) {
        Object value = arguments.get(key);
        return value == null ? "" : value.toString().trim();
    }

    private Map<String, Object> symbolMatchOutput(CompanySymbolMatch match) {
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("company", match.company());
        output.put("symbol", match.symbol());
        output.put("exchange", match.exchange());
        output.put("provider", match.provider());
        output.put("status", match.status());
        output.put("confidence", match.confidence());
        output.put("message", match.message());
        return output;
    }

    private String normalizeSymbolQuery(String query) {
        return query == null ? "" : query.toLowerCase(Locale.ROOT).replace(".", "").trim();
    }

    private boolean shouldUseAgent(String prompt) {
        String lower = prompt.toLowerCase(Locale.ROOT);
        return !syntheticFilingRepository.inferTickers(prompt).isEmpty()
                || isCompanyProfitabilityPrompt(prompt)
                || lower.contains("compare that")
                || lower.contains("compare it")
                || lower.contains("compare this")
                || lower.contains("what about")
                || lower.contains("which company");
    }

    private boolean shouldUseResearch(String prompt) {
        String lower = prompt.toLowerCase(Locale.ROOT);
        if (!FinancialPromptParser.isProfitabilityIntent(prompt)) {
            return false;
        }
        int financialNumberCount = FinancialPromptParser.financialNumberCount(prompt);
        return financialNumberCount >= 4
                || (financialNumberCount >= 2 && FinancialPromptParser.hasYear(prompt))
                || lower.contains("trend")
                || lower.contains("research")
                || lower.contains("analyze");
    }

    private boolean isCompanyProfitabilityPrompt(String prompt) {
        return FinancialPromptParser.hasYear(prompt)
                && FinancialPromptParser.financialNumberCount(prompt) == 0
                && FinancialPromptParser.companyProfitabilityTarget(prompt).isPresent();
    }
}
