package com.example.finqa.analysis;

import java.nio.file.Path;
import java.util.Map;

import com.example.finqa.external.CompanySymbolResolver;
import com.example.finqa.external.MarketQuote;
import com.example.finqa.synthetic.ExtractedFinancialValue;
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

import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.map;

class AgentOrchestratorServiceTest {

    @TempDir
    Path sessionDirectory;

    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final SyntheticFilingRepository repository = new SyntheticFilingRepository(new ObjectMapper());

    @Test
    void chat_runsFirstTurnProfitabilityWorkflow() {
        AgentOrchestratorService service = newService(sessionDirectory);

        AgentChatResponse response = service.chat(
                "demo-001",
                "Analyze Acme Cloud Systems profitability from 2021 to 2023.");

        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.intent()).isEqualTo("profitability_trend_analysis");
        assertThat(response.answer()).contains("Acme Cloud Systems profitability improved");
        assertThat(response.evidence()).hasSize(3);
        assertThat(response.extractedValues()).hasSize(6);
        assertThat(response.metrics())
                .extracting(AgentMetricResult::metric)
                .contains("Operating margin", "Percentage change in operating margin");
        assertThat(response.calculationTrace())
                .extracting(CalculationTrace::tool)
                .contains("calculate-operating-margin", "calculate-percentage-change");
        assertThat(response.evaluation().status()).isEqualTo("passed");
    }

    @Test
    void chat_reusesPriorSessionForFollowUpComparison() {
        AgentOrchestratorService service = newService(sessionDirectory);

        service.chat("demo-002", "Analyze Acme Cloud Systems profitability from 2021 to 2023.");

        AgentChatResponse response = service.chat("demo-002", "Compare that with Google.");

        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.plan())
                .filteredOn(step -> step.id().contains("ACME"))
                .extracting(AgentPlanStep::status)
                .contains("reused");
        assertThat(response.answer()).contains("improved operating margin the most");
        assertThat(response.metrics())
                .extracting(AgentMetricResult::ticker)
                .contains("ACME", "GOOG");
    }

    @Test
    void chat_reusesOnlyLatestCompanyForPronounComparison() {
        AgentOrchestratorService service = newService(sessionDirectory);

        service.chat("demo-latest", "Analyze Acme Cloud Systems profitability from 2021 to 2023.");
        service.chat("demo-latest", "Analyze BetaRetail Holdings profitability from 2021 to 2023.");

        AgentChatResponse response = service.chat("demo-latest", "Compare it with Google.");

        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.metrics())
                .extracting(AgentMetricResult::ticker)
                .contains("BETA", "GOOG")
                .doesNotContain("ACME");
        assertThat(response.plan())
                .extracting(AgentPlanStep::id)
                .doesNotContain("retrieve-ACME", "extract-ACME", "calculate-ACME");
    }

    @Test
    void chat_treatsShortCompanyMentionAsFollowUpAnalysis() {
        AgentOrchestratorService service = newService(sessionDirectory);
        service.chat("demo-short-company", "Analyze Acme Cloud Systems profitability from 2021 to 2023.");

        AgentChatResponse response = service.chat("demo-short-company", "Google");

        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.answer()).contains("Alphabet Inc. profitability");
        assertThat(response.metrics())
                .extracting(AgentMetricResult::ticker)
                .containsOnly("GOOG");
    }

    @Test
    void chat_persistsSessionAcrossServiceRestart() {
        newService(sessionDirectory).chat(
                "demo-003",
                "Analyze Acme Cloud Systems profitability from 2021 to 2023.");

        AgentChatResponse response = newService(sessionDirectory).chat(
                "demo-003",
                "Compare that with BetaRetail Holdings.");

        assertThat(response.plan())
                .filteredOn(step -> step.id().contains("ACME"))
                .extracting(AgentPlanStep::status)
                .contains("reused");
        assertThat(response.metrics())
                .extracting(AgentMetricResult::ticker)
                .contains("ACME", "BETA");
    }

    @Test
    void chat_rejectsUnsupportedComparisonTargetInsteadOfReusingMemory() {
        AgentOrchestratorService service = newService(sessionDirectory);
        service.chat("demo-004", "Analyze Acme Cloud Systems profitability from 2021 to 2023.");

        AgentChatResponse response = service.chat("demo-004", "Compare that with Tesla.");

        assertThat(response.status()).isEqualTo("unsupported");
        assertThat(response.answer()).contains("not in the synthetic filing dataset");
        assertThat(response.metrics()).isEmpty();
    }

    @Test
    void chat_recordsConversationInSpringAiChatMemory() {
        ChatMemory chatMemory = MessageWindowChatMemory.builder()
                .maxMessages(20)
                .build();
        AgentSessionService sessionService = new AgentSessionService(
                new ObjectMapper(), sessionDirectory, chatMemory);
        AgentOrchestratorService service = newService(sessionService);

        service.chat("spring-ai-memory-demo", "Analyze Acme Cloud Systems profitability from 2021 to 2023.");

        assertThat(sessionService.chatMemoryMessages("spring-ai-memory-demo"))
                .extracting(Message::getMessageType)
                .containsExactly(MessageType.USER, MessageType.ASSISTANT);
    }

    @Test
    void chat_runsRealCompanyFundamentalsWorkflowWithFixtureProvider() {
        FixtureFinancialStatementProvider provider = FixtureFinancialStatementProvider.appleAndMicrosoft();
        AgentOrchestratorService service = newService(sessionDirectory, new PlannerService(repository,
                new CompanySymbolResolver(Map.of("apple", "AAPL"), provider)), provider);

        AgentChatResponse response = service.chat(
                "real-demo-001",
                "Analyze Apple profitability from 2021 to 2023.");

        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.answer()).contains("Apple Inc. profitability");
        assertThat(response.plan())
                .extracting(AgentPlanStep::id)
                .contains("resolve-AAPL", "retrieve-AAPL", "extract-AAPL", "calculate-AAPL");
        assertThat(response.evidence()).hasSize(3);
        assertThat(response.evidence())
                .allMatch(evidence -> "external-fundamentals".equals(evidence.sourceType())
                        && "Fixture".equals(evidence.provider())
                        && "USD".equals(evidence.currency()));
        assertThat(response.extractedValues())
                .extracting(ExtractedFinancialValue::field)
                .contains("revenue", "operatingIncome");
        assertThat(response.toolCalls())
                .extracting(AgentToolCall::tool)
                .contains("search-company-symbols", "get-financial-statements",
                        "calculate-operating-margin", "calculate-percentage-change");
        AgentToolCall resolutionCall = response.toolCalls().stream()
                .filter(call -> "search-company-symbols".equals(call.tool()))
                .findFirst()
                .orElseThrow();
        assertThat(resolutionCall.output())
                .asInstanceOf(map(String.class, Object.class))
                .containsEntry("symbol", "AAPL")
                .containsEntry("provider", "manual")
                .containsEntry("message", "Explicit ticker supplied.");
        assertThat(response.evaluation().status()).isEqualTo("passed");
    }

    @Test
    void chat_usesLlmPlannerForCompanyAndYearExtraction() {
        FixtureFinancialStatementProvider provider = FixtureFinancialStatementProvider.appleAndMicrosoft();
        CompanySymbolResolver resolver = new CompanySymbolResolver(Map.of(
                "apple", "AAPL",
                "microsoft", "MSFT"), provider);
        AgentPromptPlanner promptPlanner = (prompt, session) -> new AgentPromptPlan(
                "ready",
                "profitability_trend_analysis",
                java.util.List.of("Apple", "Microsoft"),
                2021,
                2023,
                "operating_margin",
                true,
                false,
                "LLM extracted companies and date range");
        AgentOrchestratorService service = newService(sessionDirectory,
                new PlannerService(repository, resolver, promptPlanner), provider);

        AgentChatResponse response = service.chat(
                "real-demo-llm-planner",
                "Compare Apple profitability with Microsoft from 2021 to 2023.");

        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.plan())
                .extracting(AgentPlanStep::id)
                .contains("resolve-AAPL", "resolve-MSFT", "compare-companies");
        assertThat(response.metrics())
                .extracting(AgentMetricResult::ticker)
                .contains("AAPL", "MSFT");
    }

    @Test
    void chat_usesLlmPlannerForPeRatioComparisonWithPriorCompanies() {
        FixtureFinancialStatementProvider provider = FixtureFinancialStatementProvider.appleAndMicrosoft();
        CompanySymbolResolver resolver = new CompanySymbolResolver(Map.of(
                "apple", "AAPL",
                "microsoft", "MSFT"), provider);
        AgentPromptPlanner promptPlanner = (prompt, session) -> {
            if (prompt.toLowerCase().contains("p/e")) {
                return new AgentPromptPlan(
                        "ready",
                        "valuation_comparison",
                        java.util.List.of(),
                        null,
                        null,
                        "pe_ratio",
                        true,
                        true,
                        "LLM reused prior companies for valuation comparison");
            }
            return new AgentPromptPlan(
                    "ready",
                    "profitability_trend_analysis",
                    java.util.List.of("Apple", "Microsoft"),
                    2021,
                    2023,
                    "operating_margin",
                    true,
                    false,
                    "LLM extracted companies and date range");
        };
        AgentOrchestratorService service = newService(sessionDirectory,
                new PlannerService(repository, resolver, promptPlanner), provider);

        service.chat("real-demo-pe-ratio", "Compare Apple profitability with Microsoft from 2021 to 2023.");
        AgentChatResponse response = service.chat("real-demo-pe-ratio", "Compare P/E ratio");

        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.intent()).isEqualTo("valuation_comparison");
        assertThat(response.plan())
                .extracting(AgentPlanStep::id)
                .contains("quote-AAPL", "quote-MSFT", "calculate-AAPL", "calculate-MSFT", "compare-companies");
        assertThat(response.toolCalls())
                .extracting(AgentToolCall::tool)
                .contains("get-market-quote", "get-financial-statements", "calculate-pe-ratio");
        assertThat(response.metrics())
                .filteredOn(metric -> "P/E ratio".equals(metric.metric()))
                .extracting(AgentMetricResult::ticker)
                .contains("AAPL", "MSFT");
        assertThat(response.answer()).contains("P/E");
    }

    @Test
    void chat_reusesRealCompanyFundamentalsForFollowUpComparison() {
        FixtureFinancialStatementProvider provider = FixtureFinancialStatementProvider.appleAndMicrosoft();
        AgentOrchestratorService service = newService(sessionDirectory, new PlannerService(repository,
                new CompanySymbolResolver(Map.of("apple", "AAPL", "microsoft", "MSFT"), provider)), provider);

        service.chat("real-demo-002", "Analyze Apple profitability from 2021 to 2023.");
        AgentChatResponse response = service.chat("real-demo-002", "Compare that with MSFT.");

        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.plan())
                .filteredOn(step -> step.id().contains("AAPL"))
                .extracting(AgentPlanStep::status)
                .contains("reused");
        assertThat(response.metrics())
                .extracting(AgentMetricResult::ticker)
                .contains("AAPL", "MSFT");
        assertThat(response.answer()).contains("improved operating margin the most");
    }

    @Test
    void chat_calculatesAvailableYearsAndWarnsWhenComparisonCompanyHasPartialCoverage() {
        FixtureFinancialStatementProvider provider = FixtureFinancialStatementProvider.appleAndPartialMicrosoft();
        AgentOrchestratorService service = newService(sessionDirectory, new PlannerService(repository,
                new CompanySymbolResolver(Map.of("apple", "AAPL", "microsoft", "MSFT"), provider)), provider);

        service.chat("real-demo-partial", "Analyze Apple profitability from 2021 to 2023.");
        AgentChatResponse response = service.chat("real-demo-partial", "Compare that with MSFT.");

        assertThat(response.evaluation().status()).isEqualTo("warning");
        assertThat(response.answer()).contains("could not compare full operating margin improvement");
        assertThat(response.evaluation().warnings()).contains("MSFT is missing fundamentals evidence for 2021.");
        assertThat(response.metrics())
                .filteredOn(metric -> "MSFT".equals(metric.ticker()))
                .extracting(AgentMetricResult::period)
                .contains("2022", "2023");
    }

    private AgentOrchestratorService newService(Path sessionDirectory) {
        ObjectMapper objectMapper = new ObjectMapper();
        return newService(new AgentSessionService(objectMapper, sessionDirectory));
    }

    private AgentOrchestratorService newService(AgentSessionService sessionService) {
        return newService(sessionService, new PlannerService(repository),
                FixtureFinancialStatementProvider.appleAndMicrosoft());
    }

    private AgentOrchestratorService newService(
            Path sessionDirectory,
            PlannerService plannerService,
            FixtureFinancialStatementProvider provider) {
        return newService(new AgentSessionService(new ObjectMapper(), sessionDirectory), plannerService, provider);
    }

    private AgentOrchestratorService newService(
            AgentSessionService sessionService,
            PlannerService plannerService,
            FixtureFinancialStatementProvider provider) {
        return new AgentOrchestratorService(
                sessionService,
                plannerService,
                new SyntheticFilingRetrievalTool(repository, meterRegistry),
                new SyntheticFinancialValueExtractionTool(meterRegistry),
                new FinancialStatementTool(provider, meterRegistry),
                new FinancialStatementEvidenceAdapter(),
                new FinancialMathTools(meterRegistry),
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
                new CompanySymbolTool(new CompanySymbolResolver(Map.of(), provider)),
                new AgentEvaluatorService(),
                new AgentResponseComposer(repository));
    }
}
