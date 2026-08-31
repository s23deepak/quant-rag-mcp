package com.example.finqa.analysis;

import java.nio.file.Path;
import java.util.Map;

import com.example.finqa.external.CompanySymbolResolver;
import com.example.finqa.synthetic.ExtractedFinancialValue;
import com.example.finqa.synthetic.SyntheticFilingRepository;
import com.example.finqa.synthetic.SyntheticFilingRetrievalTool;
import com.example.finqa.synthetic.SyntheticFinancialValueExtractionTool;
import com.example.finqa.support.FixtureFinancialStatementProvider;
import com.example.finqa.tools.FinancialStatementTool;
import com.example.finqa.tools.FinancialMathTools;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;

import static org.assertj.core.api.Assertions.assertThat;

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
        assertThat(response.evaluation().status()).isEqualTo("passed");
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
                new AgentEvaluatorService(),
                new AgentResponseComposer(repository));
    }
}
