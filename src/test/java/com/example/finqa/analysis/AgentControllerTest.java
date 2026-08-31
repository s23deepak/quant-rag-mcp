package com.example.finqa.analysis;

import java.nio.file.Path;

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

class AgentControllerTest {

    @TempDir
    Path sessionDirectory;

    @Test
    void controller_returnsAgentChatResponse() {
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        ObjectMapper objectMapper = new ObjectMapper();
        SyntheticFilingRepository repository = new SyntheticFilingRepository(new ObjectMapper());
        AgentOrchestratorService service = new AgentOrchestratorService(
                new AgentSessionService(objectMapper, sessionDirectory),
                new PlannerService(repository),
                new SyntheticFilingRetrievalTool(repository, meterRegistry),
                new SyntheticFinancialValueExtractionTool(meterRegistry),
                new FinancialStatementTool(FixtureFinancialStatementProvider.appleAndMicrosoft(), meterRegistry),
                new FinancialStatementEvidenceAdapter(),
                new FinancialMathTools(meterRegistry),
                new AgentEvaluatorService(),
                new AgentResponseComposer(repository));
        AgentController controller = new AgentController(service);

        AgentChatResponse response = controller.chat(new AgentChatRequest(
                "controller-demo",
                "Analyze Acme Cloud Systems profitability from 2021 to 2023."));

        assertThat(response.sessionId()).isEqualTo("controller-demo");
        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.toolCalls())
                .extracting(AgentToolCall::tool)
                .contains(
                        "retrieve-synthetic-filing-context",
                        "extract-financial-values",
                        "calculate-operating-margin",
                        "calculate-percentage-change");
    }
}
