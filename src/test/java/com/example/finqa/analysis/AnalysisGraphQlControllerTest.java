package com.example.finqa.analysis;

import java.nio.file.Path;

import com.example.finqa.external.FinancialStatementResult;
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

import static org.assertj.core.api.Assertions.assertThat;

class AnalysisGraphQlControllerTest {

    @TempDir
    Path sessionDirectory;

    @Test
    void analyzePrompt_usesSharedPromptAnalysisService() {
        AnalysisGraphQlController controller = newController();

        AnalysisResponse response = controller.analyzePrompt(
                "Calculate current ratio with current assets 300 and current liabilities 150");

        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.metric()).isEqualTo("Current ratio");
        assertThat(response.result()).isEqualTo(2.0);
        assertThat(response.answer()).isEqualTo("The current ratio is 2.00");
    }

    @Test
    void researchCopilot_usesSharedResearchService() {
        AnalysisGraphQlController controller = newController();

        ResearchResponse response = controller.researchCopilot(
                "Analyze profitability from 2018 to 2020 using operating margin with operating income 80 " +
                        "and net sales 400 in 2018, and operating income 120 and net sales 500 in 2020.");

        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.intent()).isEqualTo("profitability_trend_analysis");
        assertThat(response.metrics()).hasSize(3);
        assertThat(response.metrics().get(0).result()).isEqualTo(20.0);
        assertThat(response.metrics().get(1).result()).isEqualTo(24.0);
        assertThat(response.metrics().get(2).tool()).isEqualTo("calculate-percentage-change");
        assertThat(response.metrics().get(2).result()).isEqualTo(20.0);
    }

    @Test
    void agentChat_usesSharedAgentOrchestrator() {
        AnalysisGraphQlController controller = newController();

        AgentGraphQlResponse response = controller.agentChat(
                "graphql-demo",
                "Analyze Acme Cloud Systems profitability from 2021 to 2023.");

        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.answer()).contains("Acme Cloud Systems profitability improved");
        assertThat(response.toolCalls())
                .extracting(AgentGraphQlToolCall::tool)
                .contains("retrieve-synthetic-filing-context", "calculate-operating-margin");
    }

    @Test
    void financialStatements_usesSharedStatementTool() {
        AnalysisGraphQlController controller = newController();

        FinancialStatementResult response = controller.financialStatements("AAPL", "Apple Inc.", 2021, 2023);

        assertThat(response.status()).isEqualTo("ok");
        assertThat(response.rows()).hasSize(3);
        assertThat(response.rows().get(0).reportedCurrency()).isEqualTo("USD");
    }

    private AnalysisGraphQlController newController() {
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        FinancialMathTools mathTools = new FinancialMathTools(meterRegistry);
        SyntheticFilingRepository repository = new SyntheticFilingRepository(new ObjectMapper());
        AgentOrchestratorService agentService = new AgentOrchestratorService(
                new AgentSessionService(new ObjectMapper(), sessionDirectory),
                new PlannerService(repository),
                new SyntheticFilingRetrievalTool(repository, meterRegistry),
                new SyntheticFinancialValueExtractionTool(meterRegistry),
                new FinancialStatementTool(FixtureFinancialStatementProvider.appleAndMicrosoft(), meterRegistry),
                new FinancialStatementEvidenceAdapter(),
                mathTools,
                new AgentEvaluatorService(),
                new AgentResponseComposer(repository));
        FinancialStatementTool financialStatementTool = new FinancialStatementTool(
                FixtureFinancialStatementProvider.appleAndMicrosoft(), meterRegistry);
        return new AnalysisGraphQlController(
                new PromptAnalysisService(mathTools),
                new ResearchCopilotService(mathTools),
                agentService,
                financialStatementTool);
    }
}
