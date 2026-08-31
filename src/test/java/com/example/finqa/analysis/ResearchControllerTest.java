package com.example.finqa.analysis;

import com.example.finqa.tools.FinancialMathTools;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ResearchControllerTest {

    private final FinancialMathTools mathTools = new FinancialMathTools(new SimpleMeterRegistry());
    private final ResearchController controller = new ResearchController(new ResearchCopilotService(mathTools));

    @Test
    void research_returnsStructuredResearchResponse() {
        ResearchResponse response = controller.research(new ResearchRequest(
                "Analyze profitability using ROE with net income 50 and shareholder equity 200 in 2020."));

        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.metrics()).hasSize(1);
        assertThat(response.metrics().get(0).metric()).isEqualTo("Return on equity");
        assertThat(response.metrics().get(0).result()).isEqualTo(25.0);
        assertThat(response.nextActions()).contains("Add another period to produce a trend comparison.");
    }
}
