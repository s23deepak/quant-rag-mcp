package com.example.finqa.analysis;

import java.nio.file.Path;
import java.util.Map;

import com.example.finqa.external.CompanySymbolResolver;
import com.example.finqa.external.MarketQuote;
import com.example.finqa.synthetic.SyntheticFilingRepository;
import com.example.finqa.synthetic.SyntheticFilingRetrievalTool;
import com.example.finqa.synthetic.SyntheticFinancialValueExtractionTool;
import com.example.finqa.support.FixtureFinancialStatementProvider;
import com.example.finqa.tools.CompanySymbolTool;
import com.example.finqa.tools.FinancialStatementTool;
import com.example.finqa.tools.FinancialMathTools;
import com.example.finqa.tools.MarketDataTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.map;

class AssistantChatRouterServiceTest {

    @TempDir
    Path sessionDirectory;

    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final SyntheticFilingRepository repository = new SyntheticFilingRepository(objectMapper);

    @Test
    void chat_routesSimpleMetricPromptToCalculationWorkflow() {
        AssistantChatResponse response = newRouter().chat(
                "router-demo",
                "Calculate current ratio with current assets 300 and current liabilities 150");

        assertThat(response.workflow()).isEqualTo("calculation");
        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.analysis().metric()).isEqualTo("Current ratio");
        assertThat(response.research()).isNull();
        assertThat(response.agent()).isNull();
    }

    @Test
    void chat_usesClassifierRouteBeforeDeterministicFallback() {
        AssistantChatResponse response = newRouter(
                new PlannerService(repository),
                ignored -> new AssistantRouteDecision("research|calculation", "forced by test classifier"))
                .chat("router-classifier-demo",
                        "Calculate current ratio with current assets 300 and current liabilities 150");

        assertThat(response.workflow()).isEqualTo("research");
        assertThat(response.routeSource()).isEqualTo("llm");
        assertThat(response.analysis()).isNull();
        assertThat(response.research()).isNotNull();
    }

    @Test
    void chat_executesClassifierRequestedSymbolToolBeforeAgentPlanning() {
        AssistantChatResponse response = newRouterWithExternalFundamentals(
                ignored -> new AssistantRouteDecision(
                        "agent",
                        "named company profitability over fiscal years",
                        java.util.List.of(new AssistantToolCallRequest(
                                "search-company-symbols",
                                Map.of("query", "Apple")))))
                .chat("router-tool-call-demo", "Analyze Apple profitability from 2021 to 2023.");

        assertThat(response.workflow()).isEqualTo("agent");
        assertThat(response.routeSource()).isEqualTo("llm");
        assertThat(response.agent().toolCalls().get(0).tool()).isEqualTo("search-company-symbols");
        assertThat(response.agent().toolCalls().get(0).output())
                .asInstanceOf(map(String.class, Object.class))
                .containsEntry("symbol", "AAPL")
                .containsEntry("status", "resolved");
    }

    @Test
    void chat_routesPromptSuppliedTrendToResearchWorkflow() {
        AssistantChatResponse response = newRouter().chat(
                "router-demo",
                "Analyze profitability from 2018 to 2020 using operating margin with operating income 80 " +
                        "and net sales 400 in 2018, and operating income 120 and net sales 500 in 2020.");

        assertThat(response.workflow()).isEqualTo("research");
        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.research().metrics()).hasSize(3);
        assertThat(response.analysis()).isNull();
        assertThat(response.agent()).isNull();
    }

    @Test
    void chat_correctsClassifierCalculationRouteForPromptSuppliedTrend() {
        AssistantChatResponse response = newRouter(
                new PlannerService(repository),
                ignored -> new AssistantRouteDecision("calculation", "misclassified by test classifier"))
                .chat("router-trend-guard-demo",
                        "Analyze profitability from 2018 to 2020 using operating margin with operating income 80 " +
                                "and net sales 400 in 2018, and operating income 120 and net sales 500 in 2020.");

        assertThat(response.workflow()).isEqualTo("research");
        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.routeReason()).contains("Corrected LLM route");
        assertThat(response.research().metrics()).hasSize(3);
        assertThat(response.analysis()).isNull();
    }

    @Test
    void chat_routesSyntheticCompanyPromptToAgentWorkflow() {
        AssistantChatResponse response = newRouter().chat(
                "router-agent-demo",
                "Analyze Acme Cloud Systems profitability from 2021 to 2023.");

        assertThat(response.workflow()).isEqualTo("agent");
        assertThat(response.sessionId()).isEqualTo("router-agent-demo");
        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.agent().metrics())
                .extracting(AgentMetricResult::ticker)
                .contains("ACME");
    }

    @Test
    void chat_routesUnsupportedCompanyProfitabilityPromptToAgentWorkflow() {
        AssistantChatResponse response = newRouterWithExternalFundamentals().chat(
                "router-unsupported-company-demo",
                "Analyze Audi profitability from 2021 to 2023");

        assertThat(response.workflow()).isEqualTo("agent");
        assertThat(response.status()).isEqualTo("unsupported");
        assertThat(response.answer()).contains("Audi requires official-publication data");
        assertThat(response.research()).isNull();
    }

    @Test
    void chat_routesRealCompanyProfitabilityPromptToAgentWorkflow() {
        AssistantChatResponse response = newRouterWithExternalFundamentals().chat(
                "router-real-company-demo",
                "Analyze Apple profitability from 2021 to 2023.");

        assertThat(response.workflow()).isEqualTo("agent");
        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.answer()).contains("Apple Inc. profitability");
        assertThat(response.agent().evidence())
                .allMatch(evidence -> "external-fundamentals".equals(evidence.sourceType()));
        assertThat(response.agent().toolCalls())
                .extracting(AgentToolCall::tool)
                .contains("search-company-symbols", "get-financial-statements", "calculate-operating-margin");
    }

    @Test
    void chat_routesFollowUpToAgentWorkflowWithSessionMemory() {
        AssistantChatRouterService router = newRouter();
        router.chat("router-follow-up-demo", "Analyze Acme Cloud Systems profitability from 2021 to 2023.");

        AssistantChatResponse response = router.chat("router-follow-up-demo", "Compare that with Google.");

        assertThat(response.workflow()).isEqualTo("agent");
        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.agent().metrics())
                .extracting(AgentMetricResult::ticker)
                .contains("ACME", "GOOG");
    }

    @Test
    void chat_routesCompareThisFollowUpToAgentWorkflow() {
        AssistantChatRouterService router = newRouterWithExternalFundamentals();
        router.chat("router-compare-this-demo", "Analyze Apple profitability from 2021 to 2023.");

        AssistantChatResponse response = router.chat("router-compare-this-demo", "compare this with samsung");

        assertThat(response.workflow()).isEqualTo("agent");
        assertThat(response.agent().plan())
                .extracting(AgentPlanStep::id)
                .contains("resolve-AAPL", "resolve-005930.KS");
    }

    @Test
    void chat_doesNotIncludeDateClauseInComparisonCompanyName() {
        AssistantChatRouterService router = newRouterWithExternalFundamentals(prompt -> new AssistantRouteDecision(
                "agent",
                "follow-up company comparison over fiscal years",
                java.util.List.of(
                        new AssistantToolCallRequest("search-company-symbols", Map.of("query", "Apple")),
                        new AssistantToolCallRequest("search-company-symbols", Map.of("query", "Microsoft")))));

        AssistantChatResponse response = router.chat(
                "router-compare-date-clause-demo",
                "Compare Apple profitability with Microsoft from 2021 to 2023.");

        assertThat(response.workflow()).isEqualTo("agent");
        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.agent().plan())
                .extracting(AgentPlanStep::id)
                .contains("resolve-AAPL", "resolve-MSFT")
                .doesNotContain("resolve-MICROSOFT FROM");
        assertThat(response.agent().metrics())
                .extracting(AgentMetricResult::ticker)
                .contains("AAPL", "MSFT");
        assertThat(response.answer()).doesNotContain("Microsoft from");
    }

    @Test
    void chat_reusesAmbiguousSymbolPromptContextWhenUserProvidesTicker() {
        FixtureFinancialStatementProvider provider = FixtureFinancialStatementProvider.nokiaWithAmbiguousNameSearch();
        CompanySymbolResolver resolver = new CompanySymbolResolver(Map.of(), provider);
        AssistantChatRouterService router = newRouter(
                new PlannerService(repository, resolver),
                prompt -> {
                    String query = prompt.equalsIgnoreCase("NOK") ? "NOK" : "Nokia";
                    return new AssistantRouteDecision(
                            "agent",
                            "named company profitability over fiscal years",
                            java.util.List.of(new AssistantToolCallRequest(
                                    "search-company-symbols",
                                    Map.of("query", query))));
                },
                provider,
                resolver);

        AssistantChatResponse ambiguous = router.chat(
                "router-ambiguous-symbol-demo",
                "Analyze Nokia profitability from 2021 to 2023");
        AssistantChatResponse resolved = router.chat("router-ambiguous-symbol-demo", "NOK");

        assertThat(ambiguous.status()).isEqualTo("unsupported");
        assertThat(ambiguous.answer()).contains("Multiple symbol candidates");
        assertThat(resolved.status()).isEqualTo("complete");
        assertThat(resolved.answer()).contains("Nokia Oyj profitability");
        assertThat(resolved.agent().metrics())
                .extracting(AgentMetricResult::period)
                .contains("2021", "2022", "2023", "2021 to 2023");
    }

    @Test
    void chat_preservesProfitabilityIntentWhenFollowUpCompanyCannotBeResolved() {
        AssistantChatRouterService router = newRouterWithExternalFundamentals(prompt -> {
            String query = prompt.equalsIgnoreCase("Dell") ? "Dell" : "Apple";
            return new AssistantRouteDecision(
                    "agent",
                    "ticker or named company request",
                    java.util.List.of(new AssistantToolCallRequest(
                            "search-company-symbols",
                            Map.of("query", query))));
        });

        router.chat("router-unresolved-follow-up-demo", "Analyze Apple profitability from 2021 to 2023.");
        AssistantChatResponse response = router.chat("router-unresolved-follow-up-demo", "Dell");

        assertThat(response.workflow()).isEqualTo("agent");
        assertThat(response.status()).isEqualTo("unsupported");
        assertThat(response.agent().intent()).isEqualTo("profitability_trend_analysis");
        assertThat(response.answer()).contains("Dell requires official-publication data");
        assertThat(response.answer()).doesNotContain("This first agent slice supports profitability trend analysis only");
    }

    private AssistantChatRouterService newRouter() {
        return newRouter(new PlannerService(repository));
    }

    private AssistantChatRouterService newRouterWithExternalFundamentals() {
        return newRouterWithExternalFundamentals(
                ignored -> AssistantRouteDecision.unavailable("No classifier in unit test."));
    }

    private AssistantChatRouterService newRouterWithExternalFundamentals(AssistantIntentClassifier intentClassifier) {
        FixtureFinancialStatementProvider provider = FixtureFinancialStatementProvider.appleAndMicrosoft();
        CompanySymbolResolver resolver = new CompanySymbolResolver(Map.of(
                "apple", "AAPL",
                "microsoft", "MSFT",
                "samsung", "005930.KS"), provider);
        return newRouter(new PlannerService(repository, resolver), intentClassifier, provider, resolver);
    }

    private AssistantChatRouterService newRouter(PlannerService plannerService) {
        return newRouter(
                plannerService,
                ignored -> AssistantRouteDecision.unavailable("No classifier in unit test."));
    }

    private AssistantChatRouterService newRouter(
            PlannerService plannerService,
            AssistantIntentClassifier intentClassifier) {
        FixtureFinancialStatementProvider provider = FixtureFinancialStatementProvider.appleAndMicrosoft();
        CompanySymbolResolver resolver = new CompanySymbolResolver(Map.of(
                "apple", "AAPL",
                "microsoft", "MSFT",
                "samsung", "005930.KS"), provider);
        return newRouter(plannerService, intentClassifier, provider, resolver);
    }

    private AssistantChatRouterService newRouter(
            PlannerService plannerService,
            AssistantIntentClassifier intentClassifier,
            FixtureFinancialStatementProvider provider,
            CompanySymbolResolver resolver) {
        CompanySymbolTool companySymbolTool = new CompanySymbolTool(resolver);
        FinancialMathTools mathTools = new FinancialMathTools(meterRegistry);
        AgentOrchestratorService orchestratorService = new AgentOrchestratorService(
                new AgentSessionService(objectMapper, sessionDirectory),
                plannerService,
                new SyntheticFilingRetrievalTool(repository, meterRegistry),
                new SyntheticFinancialValueExtractionTool(meterRegistry),
                new FinancialStatementTool(provider, meterRegistry),
                new FinancialStatementEvidenceAdapter(),
                mathTools,
                new MarketDataTool(symbol -> new MarketQuote(
                        symbol,
                        "AAPL".equalsIgnoreCase(symbol) ? 231.59 : 513.53,
                        "USD",
                        "fixture-market-data",
                        "2026-08-28T20:00:01Z",
                        "fixture latest available",
                        "ok",
                        "Fixture quote."),
                        meterRegistry),
                companySymbolTool,
                new AgentEvaluatorService(),
                new AgentResponseComposer(repository));
        return new AssistantChatRouterService(
                new PromptAnalysisService(mathTools, this::interpretCalculation),
                new ResearchCopilotService(mathTools),
                orchestratorService,
                repository,
                intentClassifier,
                companySymbolTool);
    }

    private CalculationPromptInterpretation interpretCalculation(String prompt) {
        return new CalculationPromptInterpretation(
                "current_ratio",
                Map.of("currentAssets", 300.0, "currentLiabilities", 150.0),
                "complete",
                "test interpretation");
    }
}
