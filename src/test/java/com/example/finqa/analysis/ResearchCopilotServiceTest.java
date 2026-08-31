package com.example.finqa.analysis;

import com.example.finqa.tools.FinancialMathTools;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ResearchCopilotServiceTest {

    private final ResearchCopilotService service = new ResearchCopilotService(
            new FinancialMathTools(new SimpleMeterRegistry()));

    @Test
    void research_calculatesProfitabilityTrendWithTrace() {
        ResearchResponse response = service.research(
                "Analyze profitability from 2018 to 2020 using operating margin with operating income 80 " +
                        "and net sales 400 in 2018, and operating income 120 and net sales 500 in 2020.");

        assertThat(response.status()).isEqualTo("complete");
        assertThat(response.intent()).isEqualTo("profitability_trend_analysis");
        assertThat(response.memo()).contains("Profitability improved");
        assertThat(response.metrics()).hasSize(3);
        assertThat(response.metrics().get(0).metric()).isEqualTo("Operating margin");
        assertThat(response.metrics().get(0).period()).isEqualTo("2018");
        assertThat(response.metrics().get(0).result()).isEqualTo(20.0);
        assertThat(response.metrics().get(1).period()).isEqualTo("2020");
        assertThat(response.metrics().get(1).result()).isEqualTo(24.0);
        assertThat(response.calculationTrace()).hasSize(3);
        assertThat(response.calculationTrace().get(0).tool()).isEqualTo("calculate-operating-margin");
        assertThat(response.evaluation().status()).isEqualTo("passed");
        assertThat(response.evidence()).extracting(ResearchEvidence::source).containsExactly("prompt");
    }

    @Test
    void research_returnsMissingInputsForIncompleteMetric() {
        ResearchResponse response = service.research("Analyze profitability using EBITDA margin with EBITDA 200.");

        assertThat(response.status()).isEqualTo("needs_input");
        assertThat(response.missingInputs()).containsExactly("netSales");
        assertThat(response.evaluation().warnings()).contains("Missing inputs for EBITDA margin: netSales");
    }

    @Test
    void research_rejectsUnsupportedResearchIntent() {
        ResearchResponse response = service.research("Analyze liquidity using current assets 300 and liabilities 150.");

        assertThat(response.status()).isEqualTo("unsupported");
        assertThat(response.missingInputs()).containsExactly("supported profitability metric");
        assertThat(response.memo()).contains("profitability trend analysis");
    }
}
