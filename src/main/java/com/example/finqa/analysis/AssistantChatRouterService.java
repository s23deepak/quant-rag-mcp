package com.example.finqa.analysis;

import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

    private static final Pattern NUMBER_PATTERN = Pattern.compile("[-+]?\\$?\\d[\\d,]*(?:\\.\\d+)?%?");
    private static final Pattern YEAR_PATTERN = Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b");
    private static final Pattern COMPANY_PROFITABILITY_PATTERN = Pattern.compile(
            "\\b(?:analyze|research|evaluate)\\s+([A-Za-z][A-Za-z0-9&.'-]*(?:\\s+[A-Za-z][A-Za-z0-9&.'-]*){0,4})\\s+profitability\\b",
            Pattern.CASE_INSENSITIVE);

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
        if (!isProfitabilityIntent(lower)) {
            return false;
        }
        int financialNumberCount = financialNumberCount(prompt);
        return financialNumberCount >= 4
                || (financialNumberCount >= 2 && hasYear(prompt))
                || lower.contains("trend")
                || lower.contains("research")
                || lower.contains("analyze");
    }

    private boolean isCompanyProfitabilityPrompt(String prompt) {
        return hasYear(prompt)
                && financialNumberCount(prompt) == 0
                && COMPANY_PROFITABILITY_PATTERN.matcher(prompt).find();
    }

    private boolean isProfitabilityIntent(String lower) {
        return lower.contains("profit")
                || lower.contains("operating margin")
                || lower.contains("ebitda margin")
                || lower.contains("roe")
                || lower.contains("return on equity")
                || lower.contains("eps")
                || lower.contains("earnings per share");
    }

    private int financialNumberCount(String prompt) {
        Matcher matcher = NUMBER_PATTERN.matcher(prompt);
        int count = 0;
        while (matcher.find()) {
            String rawToken = matcher.group();
            String token = rawToken
                    .replace("$", "")
                    .replace(",", "")
                    .replace("%", "");
            double value = Double.parseDouble(token);
            if (!isYear(rawToken, value)) {
                count++;
            }
        }
        return count;
    }

    private boolean hasYear(String prompt) {
        return YEAR_PATTERN.matcher(prompt).find();
    }

    private boolean isYear(String rawToken, double value) {
        String digitsOnly = rawToken.replaceAll("[^0-9]", "");
        return digitsOnly.length() == 4 && value >= 1900 && value <= 2099;
    }
}
